#!/usr/bin/env bash
set -euo pipefail

export PROJECT_ID="edgelens-cloud-2026"
export REGION="europe-west1"
export BILLING_ACCOUNT="010F40-70F09A-15B8D5"
export SA_NAME="edgelens-backend"
export SA_EMAIL="${SA_NAME}@${PROJECT_ID}.iam.gserviceaccount.com"
export REPO_NAME="edgelens"

# Sezione 1: Progetto, fatturazione e default CLI
gcloud projects create "$PROJECT_ID" --name="EdgeLens"
gcloud billing projects link "$PROJECT_ID" --billing-account="$BILLING_ACCOUNT"
gcloud config set project "$PROJECT_ID"
gcloud config set run/region "$REGION"

# Sezione 2: Abilitazione API principali
gcloud services enable \
  run.googleapis.com \
  firestore.googleapis.com \
  vision.googleapis.com \
  aiplatform.googleapis.com \
  secretmanager.googleapis.com \
  artifactregistry.googleapis.com \
  cloudbuild.googleapis.com \
  iam.googleapis.com \
  cloudresourcemanager.googleapis.com

# Sezione 4: Service Account e ruoli IAM a minimo privilegio
gcloud iam service-accounts create "$SA_NAME" \
  --display-name="EdgeLens Backend Service Account"

for ROLE in \
  "roles/datastore.user" \
  "roles/aiplatform.user" \
  "roles/secretmanager.secretAccessor" \
  "roles/serviceusage.serviceUsageConsumer" \
  "roles/logging.logWriter"
do
  gcloud projects add-iam-policy-binding "$PROJECT_ID" \
    --member="serviceAccount:${SA_EMAIL}" \
    --role="$ROLE"
done

# Sezione 4: Repository Docker su Artifact Registry
gcloud artifacts repositories create "$REPO_NAME" \
  --repository-format=docker \
  --location="$REGION" \
  --description="Docker repository per backend EdgeLens"
