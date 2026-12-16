# Diario di bordo

- 2026-12-05T15:07:00Z [Cloud - F0]: Terraform non ancora installato; installazione rimandata alla fase F4.

## [2026-12-06] Setup Infrastruttura Cloud e Firebase (Sezioni 1–4)

### Attività completate
- **Progetto GCP e Fatturazione (Sezione 1):** Creato `edgelens-cloud-2026` (`projectNumber: 234555224739`, parent `organizations/419434806130`), collegato all'account di fatturazione studenti `010F40-70F09A-15B8D5` e configurato il budget alert mensile `EdgeLens budget` da `10 $` (soglie 50%, 90%, 100%).
- **API Google Cloud (Sezione 2):** Abilitate le 9 API applicative (`run`, `firestore`, `vision`, `aiplatform`, `secretmanager`, `artifactregistry`, `cloudbuild`, `iam`, `cloudresourcemanager`); attive complessivamente 44 API incluse dipendenze di osservabilità e servizi Firebase (`identitytoolkit.googleapis.com`, `securetoken.googleapis.com`).
- **Firebase, Auth e Firestore (Sezione 3):** Collegato Firebase (piano Blaze, Google Analytics disattivato), abilitato il provider `Google` in Authentication, inizializzato Cloud Firestore `(default)` in `europe-west1` in **Modalità produzione** (backup pianificati disattivati) e registrata l'app Android `it.edgelens.app` con impronta SHA-1 di debug (`86:93:1B:21:82:93:16:C0:BE:D8:4B:76:FB:57:D3:DA:A6:10:85:79`). Verificato `google-services.json` con `client_type: 1` e `client_type: 3`.
- **IAM e Artifact Registry (Sezione 4):** Creato il Service Account `edgelens-backend@edgelens-cloud-2026.iam.gserviceaccount.com` con i 5 ruoli a minimo privilegio (`aiplatform.user`, `datastore.user`, `logging.logWriter`, `secretmanager.secretAccessor`, `serviceusage.serviceUsageConsumer`) e creato il repository Docker `edgelens` in `europe-west1`.

### Decisioni architetturali e note operative
- **Secret Manager vuoto per scelta:** Nessun segreto segnaposto creato. Firestore, Cloud Vision e Vertex AI usano Application Default Credentials (ADC) tramite `edgelens-backend`, mentre la verifica dei Firebase ID Token usa le chiavi pubbliche di Google. Secret Manager verrà popolato solo per eventuali chiavi di terze parti.
- **Separazione delle variabili d'ambiente:** `GCP_REGION` (`europe-west1`) e `VERTEX_LOCATION` (`europe-west1`) sono mantenute distinte per consentire un eventuale switch verso l'endpoint `global` di Vertex AI senza impattare Cloud Run.
- **Autenticazione API e policy di dominio:** Il backend espone un middleware che valida i Firebase ID Token (`getIdToken()` dall'app Android dopo `signInWithCredential`). Al deploy su Cloud Run verrà verificata l'eventuale restrizione organizzativa (`organizations/419434806130`) su `--allow-unauthenticated` (`allUsers`), con eventuale fallback via Firebase Hosting rewrite.
- **Follow-up mobile:** Aggiungere su Firebase gli SHA-1 di release e di Play App Signing prima della pubblicazione.

## [2026-12-07] Rifinitura Strategia Deploy Cloud Run e Documentazione Infrastruttura

### Aggiornamenti tecnici
- **Esposizione pubblica Cloud Run (`--no-invoker-iam-check`):** Per evitare blocchi legati al vincolo organizzativo *Domain Restricted Sharing* (`organizations/419434806130`), il deploy su Cloud Run utilizzerà `--no-invoker-iam-check` anziché il binding IAM `allUsers`, mantenendo l'autenticazione applicativa tramite middleware di verifica dei Firebase ID Token e limitando la scalabilità con `--max-instances=3`. Il rewrite su Firebase Hosting resta come fallback solo qualora risulti attivo `constraints/run.managed.requireInvokerIam`.
- **Hardening futuro Secret Manager:** Precisato che `roles/secretmanager.secretAccessor` verrà ristretto dal livello di progetto ai singoli segreti non appena saranno introdotte credenziali di terze parti.
- **Variabile `GEMINI_MODEL`:** Da valorizzare prima del deploy previa verifica di disponibilità in `europe-west1` (con fallback `VERTEX_LOCATION=global` se necessario).

## [2026-12-11] Sviluppo e Primo Deploy Cloud Gateway su Cloud Run (`v0.1.1`)

### Attività completate
- **Backend FastAPI (`cloud/`):** Implementati `cloud/main.py`, `cloud/requirements.txt`, `cloud/Dockerfile` e `cloud/.dockerignore` con pipeline sequenziale Cloud Vision (`LANDMARK_DETECTION`, `LABEL_DETECTION`, `TEXT_DETECTION`) -> Vertex AI Gemini (`gemini-3.5-flash-lite` su multi-region `eu`) -> calibrazione della confidenza tramite distanza GPS -> salvataggio metadati su Cloud Firestore `(default)` (collection `analyses`, coordinate arrotondate a 3 decimali ~110 m).
- **Secret Manager:** Creato il segreto `edgelens-edge-key` in `europe-west1` e assegnato `roles/secretmanager.secretAccessor` direttamente al Service Account `edgelens-backend` per proteggere `/v1/analyze` tramite header `X-Edge-Key` durante i test con `AUTH_DISABLED=1`.
- **Build & Deploy Cloud Run:** Compilata immagine `linux/amd64` (`cloud:v0.1.1` con permessi `644` su `main.py` per esecuzione con utente non privilegiato `appuser`), caricata su Artifact Registry e deployata su Cloud Run (`edgelens-cloud`, `--no-invoker-iam-check`, `--max-instances=3`, `512Mi`).
- **Smoke test:** Verificati `GET /health` (`200 OK`) e `POST /v1/analyze` (`request_id: smoke-001`) sull'URL `https://edgelens-cloud-ec66bu4nqa-ew.a.run.app`.

### Aggiornamento post-deploy (`edgelens-cloud-00003-5dl`) e verifica calibrazione GPS
- **Hardening IAM Secret Manager:** Rimosso `roles/secretmanager.secretAccessor` a livello di progetto (`edgelens-cloud-2026`), mantenendo il binding esclusivamente sul segreto `edgelens-edge-key`, e verificata la lettura del segreto sulla revisione `edgelens-cloud-00003-5dl`.
- **Verifica sicurezza `401` e benchmark a caldo:** Confermato il rifiuto con `HTTP 401` per richieste prive di header `X-Edge-Key` o con chiave errata. Su foto reale (`Colosseo_2020.jpg`, `192.495 byte`) la latenza lato server è passata da `6236 ms` a freddo (`geo-near-1`) a **`1181 ms`–`1198 ms` a caldo** (`geo-near-2`, `geo-far`).
- **Nota per `v0.1.2` e ciclo di vita modello:** Rilevato che il confronto testuale tra landmark Vision in inglese (`Colosseum`) e risposta Gemini in italiano (`Colosseo`) applica il cap prudenziale `0.70` sia su GPS vicino sia su GPS lontano (da allineare in `v0.1.2` insieme a `ALLOWED_TYPES`). Registrato controllo periodico sul ciclo di vita di `gemini-3.5-flash-lite` (ritiro non previsto prima di luglio 2027).

## [2026-12-16] Validazione End-to-End F1 e Integrazione OpenCLIP + Routing Adattivo (F2)

### Attività completate
- **Allineamento contratti (`v0.1.2`):** Aggiornato `ALLOWED_TYPES` su Cloud Run (`edgelens-cloud-00009-smf`) alle 6 classi condivise (`monument`, `statue`, `food`, `furniture`, `other`, `unknown`) e impostato `--max-instances=2` a tutela del budget.
- **Esposizione Edge con dominio statico:** Configurato il profilo Docker `tunnel` in `edge/docker-compose.yaml` con dominio fisso ngrok (`spotter-landmark-humorless.ngrok-free.dev`).
- **Inferenza OpenCLIP e Routing (`edge/app/main.py`):** Caricato `ViT-B-32` (`laion2b_s34b_b79k`) allo startup con pre-calcolo degli embedding testuali e immagine Docker PyTorch CPU-only. Implementato routing adattivo (`CONFIDENCE_THRESHOLD=0.75`, `UNKNOWN_THRESHOLD=0.40`): `food` e `furniture` sopra soglia risolti localmente sull'Edge (`~256 ms` totali), mentre `monument`, `statue`, `other`, `unknown` e casi incerti inoltrati a Cloud Run.
- **Telemetria e smoke test (`N = 10`):** Verificati entrambi i percorsi dall'app Android (`route=edge` in `256 ms` con `t_cloud=0`, `route=cloud` con mediana `2225 ms` e identificazione specifica via Vision + Gemini).

### Decisioni architetturali
- **Autenticazione:** Confermato `AUTH_DISABLED=1` su Edge e Cloud con header condiviso `X-Edge-Key` (valore in Secret Manager `edgelens-edge-key`). La configurazione Firebase Auth (`google-services.json`) resta presente ma inutilizzata per semplificare il flusso di test.

## [2026-12-16] Infrastructure as Code con Terraform (F4)

### Attività completate
- **Configurazione IaC (`infra/`):** Creati `versions.tf` (provider `hashicorp/google` `v6.50.0`), `variables.tf`, `main.tf`, `outputs.tf`, `README.md` e lock file `.terraform.lock.hcl` (commit `e617af1` su `feat/terraform`).
- **Import dello stato esistente (18 risorse):** Importati nello stato locale `terraform.tfstate` (escluso da `.gitignore`) le 9 API GCP, il Service Account `edgelens-backend`, i 4 binding IAM di progetto, il repository Artifact Registry `edgelens`, il segreto `edgelens-edge-key` con il relativo binding `roles/secretmanager.secretAccessor` e il servizio Cloud Run `edgelens-cloud`.
- **Allineamento e verifica drift:** Impostati `deletion_protection = true` e `cpu_idle = true` in `infra/main.tf`. `terraform validate` superato e `terraform plan` concluso con `0 to add, 1 to change, 0 to destroy` (diff residuo limitato a metadati `client`/`client_version` di `gcloud`, default `scaling` a livello di servizio e vecchia variabile `REV_NOTE="202612111534"`). Nessun `terraform apply` eseguito.

### Decisioni operative
- **Autenticazione Terraform:** Utilizzato `export GOOGLE_OAUTH_ACCESS_TOKEN=$(gcloud auth print-access-token)` con l'account `mazzilli.2287495@studenti.uniroma1.it` per aggirare le restrizioni OAuth dell'organizzazione Google Workspace sulle credenziali ADC locali.
