output "cloud_run_url" {
  description = "URL pubblico del servizio Cloud Run"
  value       = google_cloud_run_v2_service.cloud_gateway.uri
}

output "service_account_email" {
  description = "Service Account utilizzato da Cloud Run"
  value       = google_service_account.backend.email
}

output "artifact_registry_repo" {
  description = "Percorso del repository Docker su Artifact Registry"
  value       = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.edgelens.repository_id}"
}
