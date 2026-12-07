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
| **Location Vertex AI** | `europe-west1` | Disaccoppiata via `VERTEX_LOCATION` (fallback `global` se necessario) |
| **Backend Service Account** | `edgelens-backend@edgelens-cloud-2026.iam.gserviceaccount.com` | Ruoli IAM a minimo privilegio |
| **Artifact Registry** | `europe-west1-docker.pkg.dev/edgelens-cloud-2026/edgelens` | Formato `DOCKER` |
| **Esposizione Cloud Run** | `--no-invoker-iam-check` + `--max-instances=3` | Auth delegata al middleware Firebase ID Token (fallback: Firebase Hosting rewrite) |
| **Secret Manager** | Nessun segreto attivo | Autenticazione verso servizi Google via ADC |
| **Firestore Database** | `(default)` | Modalità produzione, località `europe-west1` |
| **Firebase Auth** | Provider `Google` abilitato | Verifica backend tramite Firebase ID Token (`getIdToken()`) |
| **Android Package** | `it.edgelens.app` | Firebase App ID `1:234555224739:android:09157c2471aefa50ee8516` |
| **Android SHA-1 (Debug)** | `86:93:1B:21:82:93:16:C0:BE:D8:4B:76:FB:57:D3:DA:A6:10:85:79` | Da integrare con SHA-1 release e Play App Signing |
| **OAuth Web Client ID** | `234555224739-18kp67jr2dctb8oag4s7lebuk30he0ai.apps.googleusercontent.com` | `client_type: 3` in `google-services.json` (solo client Android) |
| **Cloud Run Service URL** | *Da compilare al primo deploy* | URL pubblico del backend da passare al client Android |

## Ruoli IAM assegnati a `edgelens-backend`

- `roles/aiplatform.user`
- `roles/datastore.user`
- `roles/logging.logWriter`
- `roles/secretmanager.secretAccessor` *(attualmente a livello di progetto; da restringere ai singoli segreti quando verranno create chiavi esterne)*
- `roles/serviceusage.serviceUsageConsumer`
