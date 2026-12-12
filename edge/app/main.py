import csv
import io
import json
import os
import time
import uuid
from datetime import datetime, timezone
from pathlib import Path

import firebase_admin
import httpx
from fastapi import Depends, FastAPI, File, Form, HTTPException, Request, UploadFile
from firebase_admin import auth as fb_auth
from PIL import Image

CLOUD_URL = os.environ.get('CLOUD_URL', '').rstrip('/')
EDGE_KEY = os.environ.get('EDGE_KEY', '')
PROJECT_ID = os.environ.get('FIREBASE_PROJECT_ID')
AUTH_DISABLED = os.environ.get('AUTH_DISABLED') == '1'
MAX_UPLOAD = 3 * 1024 * 1024
CSV_PATH = Path(os.environ.get('CSV_PATH', 'data/requests.csv'))
CSV_FIELDS = ['request_id', 'timestamp', 't_preprocess', 't_infer', 't_cloud',
              'bytes_in', 'bytes_out', 'type', 'confidence']

if not CLOUD_URL:
    raise RuntimeError('CLOUD_URL mancante')
if not AUTH_DISABLED:
    if not PROJECT_ID:
        raise RuntimeError('FIREBASE_PROJECT_ID mancante')
    firebase_admin.initialize_app(options={'projectId': PROJECT_ID})

app = FastAPI(title='EdgeLens edge')


def log(severity, message, **fields):
    print(json.dumps({'severity': severity, 'message': message, **fields}), flush=True)


def write_csv(row):
    CSV_PATH.parent.mkdir(parents=True, exist_ok=True)
    is_new = not CSV_PATH.exists()
    with CSV_PATH.open('a', newline='') as f:
        writer = csv.DictWriter(f, fieldnames=CSV_FIELDS)
        if is_new:
            writer.writeheader()
        writer.writerow(row)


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
    return {'status': 'ok'}


@app.post('/v1/analyze')
async def analyze(request: Request, image: UploadFile = File(...),
                  meta: str = Form('{}'), user=Depends(verify_token)):
    rid = request.state.request_id
    t_start = time.perf_counter()

    data = await image.read()
    if len(data) > MAX_UPLOAD:
        raise HTTPException(status_code=413, detail='Immagine troppo grande (max 3 MB)')

    # meta: JSON valido e di tipo oggetto
    try:
        meta_obj = json.loads(meta)
        if not isinstance(meta_obj, dict):
            raise ValueError
    except ValueError:
        raise HTTPException(status_code=400, detail='meta non è un JSON valido')

    # GPS opzionale, con validazione
    location = None
    if 'lat' in meta_obj and 'lon' in meta_obj:
        try:
            lat, lon = float(meta_obj['lat']), float(meta_obj['lon'])
        except (TypeError, ValueError):
            raise HTTPException(status_code=400, detail='lat e lon devono essere numeri')
        if not (-90 <= lat <= 90 and -180 <= lon <= 180):
            raise HTTPException(status_code=400, detail='Coordinate fuori intervallo')
        location = {'lat': lat, 'lon': lon, 'accuracy_m': meta_obj.get('accuracy_m')}

    # Il file deve essere davvero un'immagine
    try:
        img = Image.open(io.BytesIO(data))
        width, height = img.size
        img.verify()
    except Exception:
        raise HTTPException(status_code=400, detail="File non valido: non è un'immagine")

    t_preprocess = round((time.perf_counter() - t_start) * 1000)

    # F1: classificazione finta. In F2 qui arriva CLIP.
    t0 = time.perf_counter()
    kind, confidence = 'monument', 0.91
    t_infer = round((time.perf_counter() - t0) * 1000)

    # Header verso il cloud
    headers = {'X-Request-ID': rid, 'X-Edge-Key': EDGE_KEY}
    if request.headers.get('Authorization'):
        headers['Authorization'] = request.headers['Authorization']

    # Campi form-data verso il cloud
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
            resp = await client.post(f'{CLOUD_URL}/v1/analyze', files=files,
                                     data=form, headers=headers)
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

    # timing_ms deve essere un dizionario: se il cloud manda un numero, lo conserviamo come cloud_total
    if isinstance(cloud_timing, dict):
        timing = dict(cloud_timing)
    elif isinstance(cloud_timing, (int, float)):
        timing = {'cloud_total': cloud_timing}
    else:
        timing = {}
    timing.update({
        'edge_infer': t_infer,
        'edge_to_cloud': t_cloud,
        'total': round((time.perf_counter() - t_start) * 1000),
    })
    body['timing_ms'] = timing

    body['request_id'] = rid
    body.setdefault('type', kind)
    body.setdefault('type_confidence', confidence)
    body['location'] = location
    body['source'] = meta_obj.get('source')
    body['captured_at'] = meta_obj.get('captured_at')
    body['bytes'] = {'uploaded': len(data)}

    write_csv({
        'request_id': rid,
        'timestamp': datetime.now(timezone.utc).isoformat(),
        't_preprocess': t_preprocess,
        't_infer': t_infer,
        't_cloud': t_cloud,
        'bytes_in': len(data),
        'bytes_out': len(json.dumps(body).encode()),
        'type': body['type'],
        'confidence': body['type_confidence'],
    })

    log('INFO', 'analyze', request_id=rid, type=body['type'], uid=user.get('uid'),
        size=f'{width}x{height}', has_location=location is not None, t_cloud=t_cloud)
    return body