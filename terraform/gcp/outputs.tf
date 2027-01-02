output "cloud_run_url" {
  description = "Cloud Run service URL"
  value       = google_cloud_run_v2_service.app.uri
}

output "artifact_registry_repository" {
  description = "Artifact Registry Docker repository path"
  value       = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.docker.repository_id}"
}

output "redis_snapshot_bucket_name" {
  description = "GCS bucket name for Redis RDB snapshots"
  value       = google_storage_bucket.redis_snapshot.name
}

output "github_workload_identity_provider" {
  description = "Workload Identity Provider resource name (set as GCP_WORKLOAD_IDENTITY_PROVIDER secret)"
  value       = google_iam_workload_identity_pool_provider.github.name
}

output "github_service_account_email" {
  description = "Service Account email for GitHub Actions (set as GCP_SERVICE_ACCOUNT secret)"
  value       = google_service_account.github_actions.email
}
