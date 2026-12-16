locals {
  apis = toset([
    "run.googleapis.com",
    "firestore.googleapis.com",
    "vision.googleapis.com",
    "aiplatform.googleapis.com",
    "secretmanager.googleapis.com",
    "artifactregistry.googleapis.com",
    "cloudbuild.googleapis.com",
    "iam.googleapis.com",
    "cloudresourcemanager.googleapis.com",
  ])

  backend_project_roles = toset([
    "roles/datastore.user",
    "roles/aiplatform.user",
    "roles/serviceusage.serviceUsageConsumer",
    "roles/logging.logWriter",
  ])
}

resource "google_project_service" "apis" {
  for_each           = local.apis
  project            = var.project_id
  service            = each.value
  disable_on_destroy = false
}

resource "google_service_account" "backend" {
  project      = var.project_id
  account_id   = "edgelens-backend"
  display_name = "EdgeLens Backend Service Account"
  depends_on   = [google_project_service.apis]
}

resource "google_project_iam_member" "backend_roles" {
  for_each = local.backend_project_roles
  project  = var.project_id
  role     = each.value
  member   = "serviceAccount:${google_service_account.backend.email}"
}

resource "google_artifact_registry_repository" "edgelens" {
  project       = var.project_id
  location      = var.region
  repository_id = "edgelens"
  description   = "Docker repository per backend EdgeLens"
  format        = "DOCKER"
  depends_on    = [google_project_service.apis]
}

resource "google_secret_manager_secret" "edge_key" {
  project   = var.project_id
  secret_id = "edgelens-edge-key"

  replication {
    user_managed {
      replicas {
        location = var.region
      }
    }
  }

  depends_on = [google_project_service.apis]
}

resource "google_secret_manager_secret_iam_member" "backend_edge_key_access" {
  project   = var.project_id
  secret_id = google_secret_manager_secret.edge_key.secret_id
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${google_service_account.backend.email}"
}

resource "google_cloud_run_v2_service" "cloud_gateway" {
  project              = var.project_id
  name                 = "edgelens-cloud"
  location             = var.region
  ingress              = "INGRESS_TRAFFIC_ALL"
  invoker_iam_disabled = true
  deletion_protection  = true

  template {
    service_account = google_service_account.backend.email

    scaling {
      max_instance_count = var.max_instances
    }

    containers {
      image = var.cloud_image

      resources {
        limits = {
          cpu    = "1"
          memory = "512Mi"
        }
        cpu_idle          = true
        startup_cpu_boost = true
      }

      env {
        name  = "GOOGLE_CLOUD_PROJECT"
        value = var.project_id
      }
      env {
        name  = "GCP_REGION"
        value = var.region
      }
      env {
        name  = "VERTEX_LOCATION"
        value = var.vertex_location
      }
      env {
        name  = "GEMINI_MODEL"
        value = var.gemini_model
      }
      env {
        name  = "FIRESTORE_DATABASE"
        value = "(default)"
      }
      env {
        name  = "AUTH_DISABLED"
        value = var.auth_disabled
      }
      env {
        name  = "RATE_LIMIT_PER_MIN"
        value = "60"
      }
      env {
        name  = "ALLOWED_TYPES"
        value = var.allowed_types
      }
      env {
        name = "EDGE_SHARED_SECRET"
        value_source {
          secret_key_ref {
            secret  = google_secret_manager_secret.edge_key.secret_id
            version = "latest"
          }
        }
      }
    }
  }

  depends_on = [
    google_project_service.apis,
    google_secret_manager_secret_iam_member.backend_edge_key_access,
  ]
}
