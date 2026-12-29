variable "aws_region" {
  description = "AWS region to deploy resources"
  type        = string
  default     = "ap-northeast-1"
}

variable "app_name" {
  description = "Application name prefix"
  type        = string
  default     = "mail-viewer"
}

variable "github_repo" {
  description = "GitHub repository in owner/repo format for OIDC trust policy"
  type        = string
  default     = "mikuni2000/mail-viewer-public"
}

variable "task_cpu" {
  description = "Fargate task CPU units (e.g. 512 = 0.5 vCPU)"
  type        = string
  default     = "512"
}

variable "task_memory" {
  description = "Fargate task memory in MiB (e.g. 2048 = 2 GB)"
  type        = string
  default     = "2048"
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

variable "notification_email" {
  description = "Email address for Cloudflared Quick Tunnel URL notifications via SNS (leave empty to disable)"
  type        = string
  default     = ""
}

variable "auto_stop_seconds" {
  description = "Seconds before container auto-stops (default: 3600 = 1 hour; 0 or empty to disable)"
  type        = string
  default     = "3600"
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
