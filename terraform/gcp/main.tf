terraform {
  required_version = ">= 1.5.0"

  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 6.0"
    }
    google-beta = {
      source  = "hashicorp/google-beta"
      version = "~> 6.0"
    }
  }
}

provider "google" {
  project = var.project_id
  region  = var.region
}

provider "google-beta" {
  project = var.project_id
  region  = var.region
}

# --- 必要な GCP API の有効化 ---
locals {
  required_apis = toset([
    "run.googleapis.com",
    "artifactregistry.googleapis.com",
    "storage.googleapis.com",
    "iam.googleapis.com",
    "iamcredentials.googleapis.com",
    "sts.googleapis.com",
    "cloudresourcemanager.googleapis.com",
    "iap.googleapis.com",
    "secretmanager.googleapis.com",
    "aiplatform.googleapis.com",
  ])
}

resource "google_project_service" "apis" {
  for_each           = local.required_apis
  project            = var.project_id
  service            = each.value
  disable_on_destroy = false
}

# --- Artifact Registry (app & redis コンテナイメージ保管) ---
resource "google_artifact_registry_repository" "docker" {
  location      = var.region
  repository_id = var.app_name
  description   = "Docker repository for ${var.app_name} and redis sidecar"
  format        = "DOCKER"

  cleanup_policy_dry_run = false

  cleanup_policies {
    id     = "delete-untagged-old"
    action = "DELETE"
    condition {
      tag_state  = "UNTAGGED"
      older_than = "86400s"
    }
  }

  cleanup_policies {
    id     = "keep-recent-versions"
    action = "KEEP"
    most_recent_versions {
      keep_count = 2
    }
  }

  depends_on = [google_project_service.apis]
}

# --- Cloud Storage Bucket (Redis RDB Snapshot 永続化用) ---
resource "google_storage_bucket" "redis_snapshot" {
  name                        = "${var.app_name}-redis-snapshot-${var.project_id}"
  location                    = var.region
  uniform_bucket_level_access = true
  public_access_prevention    = "enforced"
  force_destroy               = true

  lifecycle_rule {
    condition {
      age = 30
    }
    action {
      type = "Delete"
    }
  }

  depends_on = [google_project_service.apis]
}

# --- Cloud Run 実行用サービスアカウント ---
resource "google_service_account" "cloud_run" {
  account_id   = "${var.app_name}-runner"
  display_name = "${var.app_name} Cloud Run Service Account"

  depends_on = [google_project_service.apis]
}

resource "google_storage_bucket_iam_member" "cloud_run_gcs" {
  bucket = google_storage_bucket.redis_snapshot.name
  role   = "roles/storage.objectUser"
  member = "serviceAccount:${google_service_account.cloud_run.email}"
}

resource "google_project_iam_member" "cloud_run_vertex_ai" {
  project = var.project_id
  role    = "roles/aiplatform.user"
  member  = "serviceAccount:${google_service_account.cloud_run.email}"
}

# --- Cloud Run v2 Service (mail-viewer + redis sidecar + GCS Volume Mount) ---
resource "google_secret_manager_secret" "app_session_encryption_key" {
  secret_id = "mail-viewer-session-encryption-key"

  replication {
    auto {}
  }

  depends_on = [google_project_service.apis]
}

resource "google_secret_manager_secret_iam_member" "cloud_run_session_key_accessor" {
  project   = var.project_id
  secret_id = google_secret_manager_secret.app_session_encryption_key.secret_id
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${google_service_account.cloud_run.email}"
}

resource "google_secret_manager_secret" "oauth_google_app_client_secret" {
  count     = var.oauth_google_app_client_id != "" ? 1 : 0
  secret_id = "${var.app_name}-google-app-client-secret"

  replication {
    auto {}
  }

  depends_on = [google_project_service.apis]
}

resource "google_secret_manager_secret_iam_member" "cloud_run_google_app_secret_accessor" {
  count     = var.oauth_google_app_client_id != "" ? 1 : 0
  project   = var.project_id
  secret_id = google_secret_manager_secret.oauth_google_app_client_secret[0].secret_id
  role      = "roles/secretmanager.secretAccessor"
  member    = "serviceAccount:${google_service_account.cloud_run.email}"
}

resource "google_cloud_run_v2_service" "app" {
  provider     = google-beta
  name         = var.app_name
  location     = var.region
  ingress      = "INGRESS_TRAFFIC_ALL"
  launch_stage = var.enable_iap ? "BETA" : "GA"
  iap_enabled  = var.enable_iap

  template {
    service_account       = google_service_account.cloud_run.email
    execution_environment = "EXECUTION_ENVIRONMENT_GEN2"
    timeout               = "3600s"

    scaling {
      min_instance_count = 0
      max_instance_count = 1
    }

    volumes {
      name = "redis-gcs"
      gcs {
        bucket    = google_storage_bucket.redis_snapshot.name
        read_only = false
      }
    }

    volumes {
      name = "session-key-vol"
      secret {
        secret = google_secret_manager_secret.app_session_encryption_key.secret_id
        items {
          version = "latest"
          path    = "session-encryption-key"
        }
      }
    }

    containers {
      name  = var.app_name
      image = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.docker.repository_id}/${var.app_name}:latest"

      depends_on = ["redis"]

      ports {
        container_port = 8080
      }

      volume_mounts {
        name       = "session-key-vol"
        mount_path = "/var/secrets/session"
      }

      resources {
        limits = {
          cpu    = var.app_cpu
          memory = var.app_memory
        }
        cpu_idle          = true
        startup_cpu_boost = true
      }

      startup_probe {
        initial_delay_seconds = 2
        timeout_seconds       = 2
        period_seconds        = 2
        failure_threshold     = 20
        http_get {
          path = "/actuator/health"
          port = 8080
        }
      }

      env {
        name  = "TZ"
        value = "Asia/Tokyo"
      }
      env {
        name  = "CACHE_TYPE"
        value = "redis"
      }
      env {
        name  = "SESSION_STORE_TYPE"
        value = "redis"
      }
      env {
        name  = "APP_SESSION_ENCRYPTION_KEY_FILE"
        value = "/var/secrets/session/session-encryption-key"
      }
      env {
        name  = "REDIS_HOST"
        value = "127.0.0.1"
      }
      env {
        name  = "REDIS_PORT"
        value = "6379"
      }
      env {
        name  = "AI_PROVIDER"
        value = "vertex-ai"
      }
      env {
        name  = "AI_VERTEX_PROJECT_ID"
        value = var.project_id
      }
      env {
        name  = "AI_VERTEX_LOCATION"
        value = "global"
      }
      env {
        name  = "AI_MODEL"
        value = "gemini-3.5-flash-lite"
      }

      dynamic "env" {
        for_each = var.imap_host != "" ? [var.imap_host] : []
        content {
          name  = "IMAP_HOST"
          value = env.value
        }
      }
      dynamic "env" {
        for_each = var.imap_dmarc_support_date != "" ? [var.imap_dmarc_support_date] : []
        content {
          name  = "IMAP_DMARC_SUPPORT_DATE"
          value = env.value
        }
      }
      dynamic "env" {
        for_each = var.imap_folder_archive_patterns != "" ? [var.imap_folder_archive_patterns] : []
        content {
          name  = "IMAP_FOLDER_ARCHIVE_PATTERNS"
          value = env.value
        }
      }
      dynamic "env" {
        for_each = var.smtp_host != "" ? [var.smtp_host] : []
        content {
          name  = "SMTP_HOST"
          value = env.value
        }
      }
      dynamic "env" {
        for_each = var.smtp_port != "" ? [var.smtp_port] : []
        content {
          name  = "SMTP_PORT"
          value = env.value
        }
      }
      dynamic "env" {
        for_each = var.oauth_google_app_client_id != "" ? [var.oauth_google_app_client_id] : []
        content {
          name  = "OAUTH_GOOGLE_APP_CLIENT_ID"
          value = env.value
        }
      }
      dynamic "env" {
        for_each = var.oauth_google_app_client_id != "" ? [google_secret_manager_secret.oauth_google_app_client_secret[0].secret_id] : []
        content {
          name = "OAUTH_GOOGLE_APP_CLIENT_SECRET"
          value_source {
            secret_key_ref {
              secret  = env.value
              version = "latest"
            }
          }
        }
      }
    }

    containers {
      name  = "redis"
      image = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.docker.repository_id}/${var.app_name}-redis:latest"

      resources {
        limits = {
          cpu    = var.redis_cpu
          memory = var.redis_memory
        }
        cpu_idle          = true
        startup_cpu_boost = true
      }

      volume_mounts {
        name       = "redis-gcs"
        mount_path = "/mnt/gcs"
      }

      startup_probe {
        initial_delay_seconds = 1
        timeout_seconds       = 2
        period_seconds        = 2
        failure_threshold     = 15
        tcp_socket {
          port = 6379
        }
      }

      env {
        name  = "REDIS_GCS_MOUNT_DIR"
        value = "/mnt/gcs"
      }
      env {
        name  = "REDIS_GCS_FILENAME"
        value = "dump.rdb"
      }
      env {
        name  = "REDIS_SYNC_INTERVAL_SECONDS"
        value = "300"
      }
      env {
        name  = "SHUTDOWN_WAIT_MAX_SECONDS"
        value = "3"
      }
      env {
        name  = "SHUTDOWN_SETTLE_SECONDS"
        value = "1"
      }
    }
  }

  lifecycle {
    ignore_changes = [
      template[0].containers[0].image,
      template[0].containers[1].image,
      client,
      client_version,
      launch_stage,
    ]
  }

  depends_on = [
    google_project_service.apis,
    google_artifact_registry_repository.docker,
    google_storage_bucket_iam_member.cloud_run_gcs,
  ]
}

# --- アクセス制御 (IAP 有効時は Google ログイン認証、無効時は IAM または公開 URL) ---
resource "google_project_service_identity" "iap" {
  provider = google-beta
  count    = var.enable_iap ? 1 : 0
  project  = var.project_id
  service  = "iap.googleapis.com"

  depends_on = [google_project_service.apis]
}

resource "google_cloud_run_v2_service_iam_member" "iap_invoker" {
  count    = var.enable_iap ? 1 : 0
  project  = google_cloud_run_v2_service.app.project
  location = google_cloud_run_v2_service.app.location
  name     = google_cloud_run_v2_service.app.name
  role     = "roles/run.invoker"
  member   = "serviceAccount:${google_project_service_identity.iap[0].email}"
}

resource "google_iap_web_cloud_run_service_iam_member" "iap_users" {
  for_each = var.enable_iap ? toset(var.invoker_members) : toset([])

  project                = google_cloud_run_v2_service.app.project
  location               = google_cloud_run_v2_service.app.location
  cloud_run_service_name = google_cloud_run_v2_service.app.name
  role                   = "roles/iap.httpsResourceAccessor"
  member                 = each.value
}

resource "google_cloud_run_v2_service_iam_member" "invokers" {
  for_each = var.enable_iap ? toset([]) : (var.allow_unauthenticated ? toset(["allUsers"]) : toset(var.invoker_members))

  project  = google_cloud_run_v2_service.app.project
  location = google_cloud_run_v2_service.app.location
  name     = google_cloud_run_v2_service.app.name
  role     = "roles/run.invoker"
  member   = each.value
}

# --- GitHub Actions Workload Identity Federation (サービスアカウントキー不要) ---
resource "google_iam_workload_identity_pool" "github" {
  workload_identity_pool_id = "${var.app_name}-github-pool"
  display_name              = "GitHub Actions Pool"

  depends_on = [google_project_service.apis]
}

resource "google_iam_workload_identity_pool_provider" "github" {
  workload_identity_pool_id          = google_iam_workload_identity_pool.github.workload_identity_pool_id
  workload_identity_pool_provider_id = "github-provider"
  display_name                       = "GitHub Actions OIDC Provider"

  attribute_mapping = {
    "google.subject"       = "assertion.sub"
    "attribute.actor"      = "assertion.actor"
    "attribute.repository" = "assertion.repository"
    "attribute.ref"        = "assertion.ref"
  }

  attribute_condition = "assertion.repository == '${var.github_repo}' && assertion.ref == 'refs/heads/main'"

  oidc {
    issuer_uri = "https://token.actions.githubusercontent.com"
  }
}

resource "google_service_account" "github_actions" {
  account_id   = "${var.app_name}-github-deploy"
  display_name = "GitHub Actions Deployer for ${var.app_name}"

  depends_on = [google_project_service.apis]
}

resource "google_service_account_iam_member" "github_actions_wif" {
  service_account_id = google_service_account.github_actions.name
  role               = "roles/iam.workloadIdentityUser"
  member             = "principalSet://iam.googleapis.com/${google_iam_workload_identity_pool.github.name}/attribute.repository/${var.github_repo}"
}

resource "google_artifact_registry_repository_iam_member" "github_actions_writer" {
  project    = var.project_id
  location   = google_artifact_registry_repository.docker.location
  repository = google_artifact_registry_repository.docker.name
  role       = "roles/artifactregistry.writer"
  member     = "serviceAccount:${google_service_account.github_actions.email}"
}

resource "google_cloud_run_v2_service_iam_member" "github_actions_deployer" {
  project  = var.project_id
  location = var.region
  name     = google_cloud_run_v2_service.app.name
  role     = "roles/run.developer"
  member   = "serviceAccount:${google_service_account.github_actions.email}"
}

resource "google_service_account_iam_member" "github_actions_run_sa_user" {
  service_account_id = google_service_account.cloud_run.name
  role               = "roles/iam.serviceAccountUser"
  member             = "serviceAccount:${google_service_account.github_actions.email}"
}
