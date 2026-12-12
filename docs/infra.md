# EdgeLens — Riferimento Infrastruttura Cloud (F0–F1)

## Parametri Principali

| Risorsa / Parametro | Valore | Note |
| :--- | :--- | :--- |
| **Nome Progetto** | `EdgeLens` | Console GCP e Firebase |
| **Project ID** | `edgelens-cloud-2026` | Identificativo univoco |
| **Project Number** | `234555224739` | Usato negli ID client OAuth e service agent |
| **Organization Parent** | `organizations/419434806130` | Inferito dominio istituzionale `studenti.uniroma1.it` |
| **Billing Account** | `010F40-70F09A-15B8D5` | Budget alert mensile a `10 $` (soglie 50%, 90%, 100%) |
| **Regione Cloud Run / AR** | `europe-west1` | Belgio |
| **Location Vertex AI** | `eu` | Multi-region UE (`aiplatform.eu.rep.googleapis.com`) |
| **Modello Gemini** | `gemini-3.5-flash-lite` | Sostituto dei modelli 2.5 ritirati; configurabile via `GEMINI_MODEL` |
| **Backend Service Account** | `edgelens-backend@edgelens-cloud-2026.iam.gserviceaccount.com` | Ruoli IAM a minimo privilegio |
| **Artifact Registry** | `europe-west1-docker.pkg.dev/edgelens-cloud-2026/edgelens` | Immagine attiva `cloud:v0.1.1` |
| **Esposizione Cloud Run** | `--no-invoker-iam-check` + `--max-instances=3` | Auth via `X-Edge-Key` con `AUTH_DISABLED=1`, poi Firebase ID Token (`AUTH_DISABLED=0`) |
| **Secret Manager** | `edgelens-edge-key` (replica in `europe-west1`) | Chiave condivisa temporanea Edge -> Cloud (`EDGE_SHARED_SECRET`) |
| **Firestore Database** | `(default)` | Modalità produzione, località `europe-west1`, collection `analyses` |
| **Firebase Auth** | Provider `Google` abilitato | Verifica backend tramite Firebase ID Token (`getIdToken()`) |
| **Android Package** | `it.edgelens.app` | Firebase App ID `1:234555224739:android:09157c2471aefa50ee8516` |
| **Android SHA-1 (Debug)** | `86:93:1B:21:82:93:16:C0:BE:D8:4B:76:FB:57:D3:DA:A6:10:85:79` | Da integrare con SHA-1 release e Play App Signing |
| **OAuth Web Client ID** | `234555224739-18kp67jr2dctb8oag4s7lebuk30he0ai.apps.googleusercontent.com` | `client_type: 3` in `google-services.json` (solo client Android) |
| **Cloud Run Service URL** | `https://edgelens-cloud-ec66bu4nqa-ew.a.run.app` | Alias deterministico: `https://edgelens-cloud-234555224739.europe-west1.run.app` |

## Ruoli IAM assegnati a `edgelens-backend`

- `roles/aiplatform.user`
- `roles/datastore.user`
- `roles/logging.logWriter`
- `roles/secretmanager.secretAccessor` *(associato direttamente al segreto `edgelens-edge-key`)*
- `roles/serviceusage.serviceUsageConsumer`
