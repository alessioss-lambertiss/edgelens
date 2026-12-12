import io
import json
import time
import uuid
from pathlib import Path

from fastapi import FastAPI, File, Form, Header, HTTPException, UploadFile
from PIL import Image

app = FastAPI(title="EdgeLens Edge")

UPLOADS = Path("uploads")
UPLOADS.mkdir(exist_ok=True)


@app.get("/health")
def health():
    return {"status": "ok"}


@app.post("/v1/analyze")
async def analyze(
    image: UploadFile = File(...),
    meta: str = Form("{}"),
    x_request_id: str | None = Header(default=None),
):
    t0 = time.perf_counter()
    request_id = x_request_id or uuid.uuid4().hex[:8]

    try:
        meta_dict = json.loads(meta)
        if not isinstance(meta_dict, dict):
            raise ValueError
    except ValueError:
        raise HTTPException(status_code=400, detail="meta non è un JSON valido")

    location = None
    if "lat" in meta_dict and "lon" in meta_dict:
        try:
            lat, lon = float(meta_dict["lat"]), float(meta_dict["lon"])
        except (TypeError, ValueError):
            raise HTTPException(status_code=400, detail="lat e lon devono essere numeri")
        if not (-90 <= lat <= 90 and -180 <= lon <= 180):
            raise HTTPException(status_code=400, detail="Coordinate fuori intervallo")
        location = {"lat": lat, "lon": lon, "accuracy_m": meta_dict.get("accuracy_m")}

    data = await image.read()
    try:
        img = Image.open(io.BytesIO(data))
        width, height = img.size
    except Exception:
        raise HTTPException(status_code=400, detail="File non valido: non è un'immagine")

    # Foto e metadati hanno lo stesso nome: uploads/<request_id>.jpg e .json
    (UPLOADS / f"{request_id}.jpg").write_bytes(data)
    (UPLOADS / f"{request_id}.json").write_text(
        json.dumps(meta_dict, ensure_ascii=False, indent=2), encoding="utf-8"
    )

    elapsed_ms = round((time.perf_counter() - t0) * 1000)
    print(f"[{request_id}] ricevuta immagine {width}x{height}, {len(data)} byte, location={location}")

    return {
        "request_id": request_id,
        "type": "unknown",
        "type_confidence": 0.0,
        "title": "Risposta finta dall'edge",
        "summary": f"Immagine ricevuta: {width}x{height} px, {len(data)} byte",
        "location": location,
        "source": meta_dict.get("source"),
        "captured_at": meta_dict.get("captured_at"),
        "timing_ms": {"edge_total": elapsed_ms},
        "bytes": {"uploaded": len(data)},
    }