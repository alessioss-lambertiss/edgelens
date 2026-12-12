# Lato Edge: setup, test e risultati

Questo documento spiega come avviare l'edge (FastAPI + Docker) e riporta i test fatti in F0/F1.
Ambiente: Mac, Python 3.12, Docker Desktop.

## 1. Setup del repository

```
cd ~/Desktop/edgelens
git branch            # branch di lavoro: feat/edge-analyze
```

## 2. Test di fattibilità di CLIP (F0)

Ambiente con PyTorch e OpenCLIP (separato da quello dell'edge):

```
cd edge
python3 -m venv .venv
source .venv/bin/activate
pip install --upgrade pip
pip install torch torchvision open_clip_torch pillow psutil
cd ..
python edge/scripts/clip_feasibility.py edgelens-photos
```

Il dataset di prova è in `edgelens-photos/<classe>/` (food, furniture, monument, other, statue), 20 foto per classe. Non è nel repository.

### Risultati (100 foto)

| Metrica | Valore |
|---|---|
| Tempo per immagine, mediana | 38 ms |
| Tempo per immagine, p95 | 49 ms |
| RAM con modello caricato | circa 1 GB |
| Accuratezza | 96/100 |

CLIP regge sull'edge con ampio margine (soglia di allarme: circa 1 s). Per Docker servono almeno 4 GB di RAM (6 GB in F2).

### Errori (4 su 100)

| Foto | Previsto | Confidenza | Ipotesi |
|---|---|---|---|
| lavastoviglie | food | 0.59 | elettrodomestico, i prompt di "furniture" parlano di sedie e tavoli |
| lavatrice | other | 0.83 | stesso motivo |
| Giacca | furniture | 0.81 | abbigliamento, nessuna classe adatta |
| palazzo moderno anonimo | monument | 0.92 | il prompt dice "historic building" |

### Limiti da ricordare (minacce alla validità)

- Le immagini sono PNG pulite di soggetti molto famosi, probabilmente presenti nei dati di training di CLIP. Con foto da telefono l'accuratezza scenderà.
- Le confidenze della classe `other` sono basse (0.62-0.80). Con soglia 0,6 la lavastoviglie (0.59) finirebbe in `unknown` e sarebbe classificata dal cloud, che è il comportamento voluto. Da provare altre soglie.

## 3. Edge finto con inoltro al cloud (F1)

### Configurazione

Copiare `edge/.env.example` in `edge/.env` e compilarlo con i valori ricevuti in privato. **Il `.env` non va mai committato.**

```
CLOUD_URL=<url del gateway Cloud Run>
EDGE_KEY=<chiave temporanea>
FIREBASE_PROJECT_ID=<id progetto>
AUTH_DISABLED=1
```

Quando il login Firebase è attivo: `AUTH_DISABLED=0` e `FIREBASE_PROJECT_ID` con l'ID vero; `EDGE_KEY` non serve più.

### Avvio con Docker (consigliato per chi fa la parte mobile)

```
cd edge
docker compose up --build
```

Fermare: `Ctrl+C` e `docker compose down`. Dopo ogni modifica al codice o al `.env` ripetere con `--build`.
Verifica: `http://localhost:8000/health` deve rispondere `{"status":"ok"}`.

L'emulatore Android raggiunge l'edge su `http://10.0.2.2:8000/`. Con un telefono vero serve l'IP del PC nella stessa rete, da aggiungere a `network_security_config.xml`.

### Avvio senza Docker (sviluppo veloce)

```
cd edge
python3 -m venv .venv
source .venv/bin/activate
pip install --upgrade pip
pip install fastapi 'uvicorn[standard]' python-multipart httpx firebase-admin pillow
python -m uvicorn app.main:app --port 8000 --env-file .env
```

### Preparare le foto di prova

Il limite di upload è 3 MB: le PNG originali sono troppo grandi. Conversione in JPEG (lato lungo 640 px, qualità 80) con `sips` (macOS), dalla cartella `edgelens/`:

```
for d in food furniture monument other statue; do
  mkdir -p "edgelens-photos-jpg/$d"
  for f in edgelens-photos/$d/*.png; do
    sips -Z 640 -s format jpeg -s formatOptions 80 "$f" --out "edgelens-photos-jpg/$d/$(basename "${f%.png}").jpg"
  done
done
```

### Prove con curl

```
curl http://localhost:8000/health

curl -i -X POST http://localhost:8000/v1/analyze \
  -F image=@../edgelens-photos-jpg/monument/Colosseo.jpg \
  -F 'meta={}' \
  -H 'X-Request-Id: edge0001'

curl -i -X POST http://localhost:8000/v1/analyze \
  -F image=@../edgelens-photos-jpg/monument/Colosseo.jpg \
  -F 'meta={"lat":41.8902,"lon":12.4922,"accuracy_m":10}' \
  -H 'X-Request-Id: edge0002'
```

Esito atteso: `200` con `request_id`, `type`, `type_confidence`, `title`, `summary`, `timing_ms`, `bytes`, `location`.

### Log e CSV

- Log del container: `docker compose logs | grep edge0001`
- Una riga per richiesta riuscita in `edge/data/requests.csv` (colonne: request_id, timestamp, t_preprocess, t_infer, t_cloud, bytes_in, bytes_out, type, confidence).

### Risultati delle prove (cloud online)

| request_id | GPS | t_cloud | cloud_total | type | confidenza |
|---|---|---|---|---|---|
| edge0001 | no | 9958 ms | 6026 ms | monument | 0.7 |
| edge0002 | sì | 10357 ms | 5455 ms | monument | 0.7 |

La differenza tra `t_cloud` (misurato dall'edge) e `cloud_total` (misurato dal cloud) è rete, cold start e invio dell'immagine. Timeout dell'edge verso il cloud: 30 s.

### Errori comuni

| Codice | Causa |
|---|---|
| 400 | `meta` non JSON, coordinate fuori intervallo, file non immagine |
| 401 | chiave o token rifiutati dal cloud (controllare `EDGE_KEY` nel `.env`, poi `--build`) |
| 413 | foto sopra 3 MB |
| 502 | cloud non raggiungibile o in errore (controllare `CLOUD_URL`, timeout) |
| 500 | bug nel codice: guardare `docker compose logs` |

### Problemi incontrati e soluzioni

- `timing_ms` del cloud è un numero, non un oggetto: l'edge lo converte in `{"cloud_total": ...}` e aggiunge i propri tempi.
- Timeout di 10 s troppo stretto per Vision + Gemini: portato a 30 s.
- Errori di battitura nel codice (`request id`, `'-Request-Id'`, `vid`): corretti.

## 4. Prossimi passi

- Merge dell'edge in `main` e prova con l'app di Alessio (stesso `request_id` in Logcat, edge e Cloud Run).
- Login Firebase: togliere `X-Edge-Key`, `AUTH_DISABLED=0`.
- F2: caricare OpenCLIP nell'edge e allineare le classi con il cloud.