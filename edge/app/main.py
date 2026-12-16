import asyncio
import csv
import io
import json
import os
import threading
import time
import uuid
from contextlib import asynccontextmanager
from datetime import datetime, timezone
from pathlib import Path

import firebase_admin
import httpx
import open_clip
import torch
from fastapi import Depends, FastAPI, File, Form, HTTPException, Request, UploadFile
from firebase_admin import auth as fb_auth
from PIL import Image

CLOUD_URL = os.environ.get('CLOUD_URL', '').rstrip('/')
EDGE_KEY = os.environ.get('EDGE_KEY', '')
PROJECT_ID = os.environ.get('FIREBASE_PROJECT_ID')
AUTH_DISABLED = os.environ.get('AUTH_DISABLED') == '1'
MAX_UPLOAD = 3 * 1024 * 1024

CLIP_MODEL = os.environ.get('CLIP_MODEL', 'ViT-B-32')
CLIP_PRETRAINED = os.environ.get('CLIP_PRETRAINED', 'laion2b_s34b_b79k')
CONFIDENCE_THRESHOLD = float(os.environ.get('CONFIDENCE_THRESHOLD', '0.75'))
UNKNOWN_THRESHOLD = float(os.environ.get('UNKNOWN_THRESHOLD', '0.40'))
EDGE_LOCAL_CLASSES = {
    c.strip().lower()
    for c in os.environ.get('EDGE_LOCAL_CLASSES', 'food,furniture').split(',')
    if c.strip()
}

CSV_PATH = Path(os.environ.get('CSV_PATH', 'data/requests.csv'))
CSV_FIELDS = [
    'request_id', 'timestamp', 'route', 'edge_type', 'edge_confidence',
    'final_type', 'final_confidence', 't_preprocess', 't_infer',
    't_cloud', 't_total', 'bytes_in', 'bytes_out',
]
_csv_lock = threading.Lock()

CLASSES = {
    'monument': ['a photo of a monument', 'a photo of a famous landmark', 'a photo of a historic building'],
    'statue': ['a photo of a statue', 'a photo of a sculpture', 'a photo of a marble statue'],
    'food': ['a photo of a dish of food', 'a close-up of a meal', 'a photo of a plate of food'],
    'furniture': ['a photo of a piece of furniture', 'a photo of a chair or a table', 'a photo of a sofa'],
    'other': ['a photo of an everyday object', 'a photo of a landscape', 'a photo of an animal'],
}

LOCAL_RESPONSES = {
    'food': (
        'Piatto o alimento',
        'Soggetto alimentare riconosciuto localmente dal nodo Edge tramite analisi visiva rapida.',
    ),
    'furniture': (
        "Elemento d'arredo",
        "Mobile o complemento d'arredo riconosciuto localmente dal nodo Edge tramite analisi visiva rapida.",
    ),
}

if not CLOUD_URL:
    raise RuntimeError('CLOUD_URL mancante')
if not AUTH_DISABLED:
    if not PROJECT_ID:
        raise RuntimeError('FIREBASE_PROJECT_ID mancante')
    firebase_admin.initialize_app(options={'projectId': PROJECT_ID})


def log(severity, message, **fields):
    print(json.dumps({'severity': severity, 'message': message, **fields}, ensure_ascii=False), flush=True)


def write_csv(row: dict):
    with _csv_lock:
        CSV_PATH.parent.mkdir(parents=True, exist_ok=True)
        if CSV_PATH.exists():
            with CSV_PATH.open('r', newline='') as f:
                existing_header = next(csv.reader(f), None)
            if existing_header and existing_header != CSV_FIELDS:
                backup = CSV_PATH.with_name(f'requests_legacy_{int(time.time())}.csv')
                CSV_PATH.replace(backup)
        is_new = not CSV_PATH.exists()
        with CSV_PATH.open('a', newline='') as f:
            writer = csv.DictWriter(f, fieldnames=CSV_FIELDS)
            if is_new:
                writer.writeheader()
            writer.writerow(row)


class ClipClassifier:
    def __init__(self, model_name: str, pretrained: str):
        t0 = time.perf_counter()
        self.model, _, self.preprocess = open_clip.create_model_and_transforms(
            model_name, pretrained=pretrained
        )
        tokenizer = open_clip.get_tokenizer(model_name)
        self.model.eval()
        self.names = list(CLASSES.keys())
        with torch.no_grad():
            feats = []
            for name in self.names:
                emb = self.model.encode_text(tokenizer(CLASSES[name]))
                emb = emb / emb.norm(dim=-1, keepdim=True)
                mean = emb.mean(dim=0)
                feats.append(mean / mean.norm())
            self.text_features = torch.stack(feats)
            self.scale = self.model.logit_scale.exp().item()
        load_ms = round((time.perf_counter() - t0) * 1000)
        log('INFO', 'clip_loaded', model=model_name, pretrained=pretrained, load_ms=load_ms)

    def predict(self, image_bytes: bytes) -> tuple[str, float]:
        img = Image.open(io.BytesIO(image_bytes)).convert('RGB')
        tensor = self.preprocess(img).unsqueeze(0)
        with torch.no_grad():
            feat = self.model.encode_image(tensor)
            feat = feat / feat.norm(dim=-1, keepdim=True)
            probs = (self.scale * feat @ self.text_features.T).softmax(dim=-1)[0]
        best_idx = int(probs.argmax())
        best_prob = float(probs[best_idx].item())
        if best_prob < UNKNOWN_THRESHOLD:
            return 'unknown', round(best_prob, 4)
        return self.names[best_idx], round(best_prob, 4)


@asynccontextmanager
async def lifespan(application: FastAPI):
    application.state.classifier = await asyncio.to_thread(
        ClipClassifier, CLIP_MODEL, CLIP_PRETRAINED
    )
    log(
        'INFO', 'edge_startup',
        confidence_threshold=CONFIDENCE_THRESHOLD,
        unknown_threshold=UNKNOWN_THRESHOLD,
        local_classes=sorted(EDGE_LOCAL_CLASSES),
        auth_disabled=AUTH_DISABLED,
    )
    yield


app = FastAPI(title='EdgeLens edge', lifespan=lifespan)


@app.middleware('http')
async def request_context(request: Request, call_next):
    rid = request.headers.get('X-Request-Id') or uuid.uuid4().hex[:8]
    request.state.request_id = rid
    start = time.perf_counter()
    response = await call_next(request)
    ms = round((time.perf_counter() - start) * 1000)
    response.headers['X-Request-Id'] = rid
    log('INFO', 'request', request_id=rid, method=request.method,
        path=request.url.path, status=response.status_code, ms=ms)
    return response


def verify_token(request: Request):
    if AUTH_DISABLED:
        return {'uid': 'dev'}
    header = request.headers.get('Authorization', '')
    if not header.startswith('Bearer '):
        raise HTTPException(status_code=401, detail='Token mancante')
    try:
        return fb_auth.verify_id_token(header[7:])
    except Exception as exc:
        log('WARNING', 'token non valido', request_id=request.state.request_id,
            error=type(exc).__name__)
        raise HTTPException(status_code=401, detail='Token non valido')


@app.get('/health')
def health():
    return {'status': 'ok', 'model': CLIP_MODEL}


@app.post('/v1/analyze')
async def analyze(request: Request, image: UploadFile = File(...),
                  meta: str = Form('{}'), user=Depends(verify_token)):
    rid = request.state.request_id
    t_start = time.perf_counter()

    data = await image.read()
    if len(data) > MAX_UPLOAD:
        raise HTTPException(status_code=413, detail='Immagine troppo grande (max 3 MB)')

    try:
        meta_obj = json.loads(meta)
        if not isinstance(meta_obj, dict):
            raise ValueError
    except ValueError:
        raise HTTPException(status_code=400, detail='meta non è un JSON valido')

    location = None
    if 'lat' in meta_obj and 'lon' in meta_obj:
        try:
            lat, lon = float(meta_obj['lat']), float(meta_obj['lon'])
        except (TypeError, ValueError):
            raise HTTPException(status_code=400, detail='lat e lon devono essere numeri')
        if not (-90 <= lat <= 90 and -180 <= lon <= 180):
            raise HTTPException(status_code=400, detail='Coordinate fuori intervallo')
        location = {'lat': lat, 'lon': lon, 'accuracy_m': meta_obj.get('accuracy_m')}

    try:
        img = Image.open(io.BytesIO(data))
        width, height = img.size
        img.verify()
    except Exception:
        raise HTTPException(status_code=400, detail="File non valido: non è un'immagine")

    t_preprocess = round((time.perf_counter() - t_start) * 1000)

    # Inferenza OpenCLIP (eseguita su thread dedicato per non bloccare l'event loop)
    t0 = time.perf_counter()
    classifier: ClipClassifier = request.app.state.classifier
    kind, confidence = await asyncio.to_thread(classifier.predict, data)
    t_infer = round((time.perf_counter() - t0) * 1000)
    edge_total_ms = t_preprocess + t_infer

    # Routing: food e furniture sopra soglia restano sull'Edge; tutto il resto va al Cloud
    resolve_on_edge = (kind in EDGE_LOCAL_CLASSES) and (confidence >= CONFIDENCE_THRESHOLD)

    if resolve_on_edge:
        title, summary = LOCAL_RESPONSES.get(
            kind, (kind.capitalize(), 'Classificato localmente dal nodo Edge.')
        )
        t_cloud = 0
        total_ms = round((time.perf_counter() - t_start) * 1000)
        body = {
            'request_id': rid,
            'type': kind,
            'type_confidence': round(confidence, 3),
            'title': title,
            'summary': summary,
            'location': location,
            'source': meta_obj.get('source'),
            'captured_at': meta_obj.get('captured_at'),
            'timing_ms': {
                'edge_preprocess': t_preprocess,
                'edge_infer': t_infer,
                'edge_total': edge_total_ms,
                'total': total_ms,
            },
            'bytes': {'uploaded': len(data)},
        }
        route = 'edge'
    else:
        headers = {'X-Request-ID': rid, 'X-Edge-Key': EDGE_KEY}
        if request.headers.get('Authorization'):
            headers['Authorization'] = request.headers['Authorization']

        form = {'edge_type': kind, 'edge_confidence': str(confidence), 'edge_label': kind}
        if location:
            form['lat'] = str(location['lat'])
            form['lon'] = str(location['lon'])
            if location['accuracy_m'] is not None:
                form['accuracy_m'] = str(location['accuracy_m'])

        files = {'image': (image.filename or 'photo.jpg', data, 'image/jpeg')}

        t1 = time.perf_counter()
        try:
            async with httpx.AsyncClient(timeout=httpx.Timeout(40.0, connect=5.0)) as client:
                resp = await client.post(
                    f'{CLOUD_URL}/v1/analyze', files=files, data=form, headers=headers
                )
        except httpx.HTTPError as exc:
            log('ERROR', 'cloud non raggiungibile', request_id=rid, error=type(exc).__name__)
            raise HTTPException(status_code=502, detail='Cloud non raggiungibile')

        t_cloud = round((time.perf_counter() - t1) * 1000)
        if resp.status_code in (401, 403):
            log('ERROR', 'cloud ha rifiutato le credenziali', request_id=rid, status=resp.status_code)
            raise HTTPException(status_code=401, detail='Credenziali rifiutate dal cloud')
        if resp.status_code >= 400:
            log('ERROR', 'errore dal cloud', request_id=rid, status=resp.status_code)
            raise HTTPException(status_code=502, detail='Errore dal cloud')

        body = resp.json()
        cloud_timing = body.get('timing_ms')
        if isinstance(cloud_timing, dict):
            timing = dict(cloud_timing)
        elif isinstance(cloud_timing, (int, float)):
            timing = {'cloud_total': cloud_timing}
        else:
            timing = {}

        total_ms = round((time.perf_counter() - t_start) * 1000)
        timing.update({
            'edge_preprocess': t_preprocess,
            'edge_infer': t_infer,
            'edge_total': edge_total_ms,
            'edge_to_cloud': t_cloud,
            'total': total_ms,
        })
        body['timing_ms'] = timing
        body['request_id'] = rid
        body.setdefault('type', kind)
        body.setdefault('type_confidence', confidence)
        body['location'] = location
        body['source'] = meta_obj.get('source')
        body['captured_at'] = meta_obj.get('captured_at')
        body['bytes'] = {'uploaded': len(data)}
        route = 'cloud'

    out_bytes = len(json.dumps(body, ensure_ascii=False).encode())
    write_csv({
        'request_id': rid,
        'timestamp': datetime.now(timezone.utc).isoformat(),
        'route': route,
        'edge_type': kind,
        'edge_confidence': confidence,
        'final_type': body['type'],
        'final_confidence': body['type_confidence'],
        't_preprocess': t_preprocess,
        't_infer': t_infer,
        't_cloud': t_cloud,
        't_total': total_ms,
        'bytes_in': len(data),
        'bytes_out': out_bytes,
    })

    log(
        'INFO', 'analyze',
        request_id=rid, route=route, edge_type=kind, edge_confidence=confidence,
        final_type=body['type'], uid=user.get('uid'), size=f'{width}x{height}',
        has_location=location is not None, t_infer=t_infer, t_cloud=t_cloud, t_total=total_ms,
    )
    return body