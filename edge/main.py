import io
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
    data = await image.read()

    try:
        img = Image.open(io.BytesIO(data))
        width, height = img.size
    except Exception:
        raise HTTPException(status_code=400, detail="File non valido: non è un'immagine")

    (UPLOADS / f"{request_id}.jpg").write_bytes(data)
    elapsed_ms = round((time.perf_counter() - t0) * 1000)
    print(f"[{request_id}] ricevuta immagine {width}x{height}, {len(data)} byte, meta={meta}")

    return {
        "request_id": request_id,
        "type": "unknown",
        "type_confidence": 0.0,
        "title": "Risposta finta dall'edge",
        "summary": f"Immagine ricevuta: {width}x{height} px, {len(data)} byte",
        "timing_ms": {"edge_total": elapsed_ms},
        "bytes": {"uploaded": len(data)},
    }