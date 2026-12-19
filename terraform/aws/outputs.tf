output "ecr_repository_url" {
  description = "ECR repository URL"
  value       = aws_ecr_repository.app.repository_url
}

output "redis_ecr_repository_url" {
  description = "ECR repository URL for Redis sidecar"
  value       = aws_ecr_repository.redis.repository_url
}

output "redis_snapshot_bucket_name" {
  description = "S3 bucket name for Redis RDB snapshots"
  value       = aws_s3_bucket.redis_snapshot.id
}

output "github_actions_role_arn" {
  description = "IAM Role ARN for GitHub Actions OIDC (set as AWS_ROLE_ARN secret)"
  value       = aws_iam_role.github_actions_ecr.arn
}

output "ecs_cluster_name" {
  description = "ECS Cluster name"
  value       = aws_ecs_cluster.main.name
}

output "ecs_task_definition_family" {
  description = "ECS Task Definition family"
  value       = aws_ecs_task_definition.app.family
}

output "ecs_security_group_id" {
  description = "Security Group ID for ECS task"
  value       = aws_security_group.ecs_task.id
}

output "public_subnet_ids" {
  description = "Public Subnet IDs for running ECS task"
  value       = aws_subnet.public[*].id
}

output "tunnel_notification_topic_arn" {
  description = "SNS Topic ARN for Quick Tunnel URL notifications (empty if notification_email is not set)"
  value       = try(aws_sns_topic.tunnel_url[0].arn, "")
}
