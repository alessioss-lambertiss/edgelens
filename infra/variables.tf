variable "project_id" {
  description = "ID del progetto Google Cloud"
  type        = string
  default     = "edgelens-cloud-2026"
}

variable "region" {
  description = "Regione GCP per Cloud Run, Artifact Registry e Secret Manager"
  type        = string
  default     = "europe-west1"
}

variable "vertex_location" {
  description = "Multi-region Vertex AI per Gemini"
  type        = string
  default     = "eu"
}

variable "gemini_model" {
  description = "Modello Gemini su Vertex AI"
  type        = string
  default     = "gemini-3.5-flash-lite"
}

variable "cloud_image" {
  description = "Immagine container del Cloud Gateway su Artifact Registry"
  type        = string
  default     = "europe-west1-docker.pkg.dev/edgelens-cloud-2026/edgelens/cloud:v0.1.2"
}

variable "allowed_types" {
  description = "Classi ammesse condivise tra Edge, Cloud e Mobile"
  type        = string
  default     = "monument,statue,food,furniture,other,unknown"
}

variable "max_instances" {
  description = "Numero massimo di istanze Cloud Run per contenimento costi"
  type        = number
  default     = 2
}

variable "auth_disabled" {
  description = "Disabilita verifica Firebase ID Token (1 = modalità test con X-Edge-Key)"
  type        = string
  default     = "1"
}
