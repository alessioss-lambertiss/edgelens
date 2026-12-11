FROM python:3.12-slim

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    PIP_NO_CACHE_DIR=1 \
    PIP_DISABLE_PIP_VERSION_CHECK=1

WORKDIR /app

COPY requirements.txt .
RUN pip install -r requirements.txt

COPY --chmod=644 main.py .

# Utente non privilegiato
RUN useradd --create-home --uid 10001 appuser
USER appuser

# Cloud Run inietta PORT (default 8080). --no-access-log: i log di richiesta li scrive main.py in JSON.
ENV PORT=8080
EXPOSE 8080
CMD exec uvicorn main:app --host 0.0.0.0 --port ${PORT} --no-access-log
