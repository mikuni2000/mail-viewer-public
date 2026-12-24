variable "project_id" {
  description = "GCP Project ID to deploy resources"
  type        = string
}

variable "region" {
  description = "GCP region to deploy resources"
  type        = string
  default     = "asia-northeast1"
}

variable "app_name" {
  description = "Application name prefix"
  type        = string
  default     = "mail-viewer"
}

variable "github_repo" {
  description = "GitHub repository in owner/repo format for Workload Identity Federation"
  type        = string
  default     = "mikuni2000/mail-viewer-public"
}

variable "app_cpu" {
  description = "Cloud Run app container CPU limit"
  type        = string
  default     = "1"
}

variable "app_memory" {
  description = "Cloud Run app container memory limit"
  type        = string
  default     = "1536Mi"
}

variable "redis_cpu" {
  description = "Cloud Run redis sidecar CPU limit"
  type        = string
  default     = "1"
}

variable "redis_memory" {
  description = "Cloud Run redis sidecar memory limit"
  type        = string
  default     = "512Mi"
}

variable "enable_iap" {
  description = "Enable Identity-Aware Proxy (Google login) directly on Cloud Run"
  type        = bool
  default     = true
}

variable "allow_unauthenticated" {
  description = "Set true to allow public unauthenticated access to Cloud Run URL"
  type        = bool
  default     = false
}

variable "invoker_members" {
  description = "IAM members allowed to invoke Cloud Run when allow_unauthenticated is false (e.g. [\"user:example@gmail.com\"])"
  type        = list(string)
  default     = []
}

variable "imap_host" {
  description = "Default IMAP server hostname (set in terraform.tfvars)"
  type        = string
  default     = ""
}

variable "imap_dmarc_support_date" {
  description = "DMARC support boundary date in YYYY/MM/DD format (set in terraform.tfvars)"
  type        = string
  default     = ""
}

variable "imap_folder_archive_patterns" {
  description = "Comma-separated archive folder name patterns (set in terraform.tfvars)"
  type        = string
  default     = ""
}

variable "smtp_host" {
  description = "SMTP server hostname for sending mail (set in terraform.tfvars)"
  type        = string
  default     = ""
}

variable "smtp_port" {
  description = "SMTP server port (default in app: 465)"
  type        = string
  default     = ""
}

variable "oauth_google_app_client_id" {
  description = "Google OIDC Client ID for APP_LOGIN (set in terraform.tfvars to enable)"
  type        = string
  default     = ""
}
