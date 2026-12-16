FROM python:3.12-slim

ENV PYTHONUNBUFFERED=1 \
    HF_HOME=/srv/.cache/huggingface \
    TORCH_HOME=/srv/.cache/torch

WORKDIR /srv

# Installa PyTorch solo CPU per evitare ~2.5 GB di librerie CUDA inutili
RUN pip install --no-cache-dir torch torchvision --index-url https://download.pytorch.org/whl/cpu

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# Pre-scarica i pesi OpenCLIP nell'immagine per evitare download all'avvio del container
RUN python -c "import open_clip; open_clip.create_model_and_transforms('ViT-B-32', pretrained='laion2b_s34b_b79k'); open_clip.get_tokenizer('ViT-B-32')"

COPY app ./app

EXPOSE 8000
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]