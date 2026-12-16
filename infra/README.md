# EdgeLens — Infrastruttura Terraform (Fase F4)

Questa directory definisce come Infrastructure as Code (IaC) le risorse Google Cloud del progetto `edgelens-cloud-2026`:
- Abilitazione delle 9 API applicative GCP (`run`, `firestore`, `vision`, `aiplatform`, `secretmanager`, `artifactregistry`, `cloudbuild`, `iam`, `cloudresourcemanager`).
- Service Account `edgelens-backend` con ruoli IAM a minimo privilegio.
- Repository Docker `edgelens` su Artifact Registry (`europe-west1`).
- Segreto `edgelens-edge-key` su Secret Manager con accesso ristretto al solo Service Account del backend.
- Servizio Cloud Run `edgelens-cloud` (`europe-west1`, `max_instance_count = 2`, `invoker_iam_disabled = true`).

## Comandi principali

~~~bash
cd infra
export GOOGLE_OAUTH_ACCESS_TOKEN=$(gcloud auth print-access-token)
terraform init
terraform fmt -check
terraform validate
terraform plan
~~~

## Import dello stato esistente (risorse create via CLI in F0/F1)

~~~bash
terraform import google_service_account.backend projects/edgelens-cloud-2026/serviceAccounts/edgelens-backend@edgelens-cloud-2026.iam.gserviceaccount.com
terraform import google_artifact_registry_repository.edgelens projects/edgelens-cloud-2026/locations/europe-west1/repositories/edgelens
terraform import google_secret_manager_secret.edge_key projects/edgelens-cloud-2026/secrets/edgelens-edge-key
terraform import google_cloud_run_v2_service.cloud_gateway projects/edgelens-cloud-2026/locations/europe-west1/services/edgelens-cloud
~~~
