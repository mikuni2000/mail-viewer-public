terraform {
  required_version = ">= 1.5.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
    archive = {
      source  = "hashicorp/archive"
      version = "~> 2.0"
    }
  }
}

provider "aws" {
  region = var.aws_region
}

data "aws_caller_identity" "current" {}

# --- Dedicated VPC & Public Subnets (NAT Gateway なしのため追加コストゼロ) ---
data "aws_availability_zones" "available" {
  state = "available"
}

resource "aws_vpc" "main" {
  cidr_block           = "10.0.0.0/16"
  enable_dns_hostnames = true
  enable_dns_support   = true

  tags = {
    Name = "${var.app_name}-vpc"
  }
}

resource "aws_internet_gateway" "main" {
  vpc_id = aws_vpc.main.id

  tags = {
    Name = "${var.app_name}-igw"
  }
}

resource "aws_subnet" "public" {
  count                   = 2
  vpc_id                  = aws_vpc.main.id
  cidr_block              = cidrsubnet(aws_vpc.main.cidr_block, 8, count.index)
  availability_zone       = data.aws_availability_zones.available.names[count.index]
  map_public_ip_on_launch = true

  tags = {
    Name = "${var.app_name}-public-${count.index + 1}"
  }
}

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.main.id

  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.main.id
  }

  tags = {
    Name = "${var.app_name}-public-rt"
  }
}

resource "aws_route_table_association" "public" {
  count          = 2
  subnet_id      = aws_subnet.public[count.index].id
  route_table_id = aws_route_table.public.id
}

# --- ECR Repository ---
resource "aws_ecr_repository" "app" {
  name                 = var.app_name
  image_tag_mutability = "MUTABLE"
  force_delete         = true

  image_scanning_configuration {
    scan_on_push = false
  }
}

resource "aws_ecr_lifecycle_policy" "app" {
  repository = aws_ecr_repository.app.name

  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Keep only the last 2 images to minimize storage cost"
        selection = {
          tagStatus   = "any"
          countType   = "imageCountMoreThan"
          countNumber = 2
        }
        action = {
          type = "expire"
        }
      }
    ]
  })
}

# --- ECR Repository (Redis Sidecar) ---
resource "aws_ecr_repository" "redis" {
  name                 = "${var.app_name}-redis"
  image_tag_mutability = "MUTABLE"
  force_delete         = true

  image_scanning_configuration {
    scan_on_push = false
  }
}

resource "aws_ecr_lifecycle_policy" "redis" {
  repository = aws_ecr_repository.redis.name

  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "Keep only the last 2 images to minimize storage cost"
        selection = {
          tagStatus   = "any"
          countType   = "imageCountMoreThan"
          countNumber = 2
        }
        action = {
          type = "expire"
        }
      }
    ]
  })
}

# --- S3 Bucket (Redis RDB Snapshot 永続化用) ---
resource "aws_s3_bucket" "redis_snapshot" {
  bucket = "${var.app_name}-redis-snapshot-${data.aws_caller_identity.current.account_id}"
}

resource "aws_s3_bucket_public_access_block" "redis_snapshot" {
  bucket = aws_s3_bucket.redis_snapshot.id

  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_server_side_encryption_configuration" "redis_snapshot" {
  bucket = aws_s3_bucket.redis_snapshot.id

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_lifecycle_configuration" "redis_snapshot" {
  bucket = aws_s3_bucket.redis_snapshot.id

  rule {
    id     = "expire-after-30-days"
    status = "Enabled"

    filter {
      prefix = "redis/"
    }

    expiration {
      days = 30
    }
  }
}

# --- GitHub Actions OIDC (IAMユーザー不要・アクセスキー不要) ---
resource "aws_iam_openid_connect_provider" "github" {
  url             = "https://token.actions.githubusercontent.com"
  client_id_list  = ["sts.amazonaws.com"]
  thumbprint_list = ["6938fd4d98bab03faadb97b34396831e3780aea1", "1c58a3a8518e8759bf075b76b750d4f2df264fcd"]
}

resource "aws_iam_role" "github_actions_ecr" {
  name = "${var.app_name}-github-ecr-role"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Principal = {
          Federated = aws_iam_openid_connect_provider.github.arn
        }
        Action = "sts:AssumeRoleWithWebIdentity"
        Condition = {
          StringEquals = {
            "token.actions.githubusercontent.com:aud" = "sts.amazonaws.com"
          }
          StringLike = {
            "token.actions.githubusercontent.com:sub" = [
              "repo:${var.github_repo}:ref:refs/heads/main",
              "repo:${split("/", var.github_repo)[0]}@*/${split("/", var.github_repo)[1]}@*:ref:refs/heads/main"
            ]
          }
        }
      }
    ]
  })
}

resource "aws_iam_role_policy_attachment" "github_actions_ecr_power_user" {
  role       = aws_iam_role.github_actions_ecr.name
  policy_arn = "arn:aws:iam::aws:policy/AmazonEC2ContainerRegistryPowerUser"
}

resource "aws_iam_role_policy" "github_actions_ecs_control" {
  name = "${var.app_name}-github-ecs-control"
  role = aws_iam_role.github_actions_ecr.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Action = [
          "ecs:RunTask",
          "ecs:StopTask",
          "ecs:ListTasks",
          "ecs:DescribeTasks",
          "ec2:DescribeSubnets",
          "ec2:DescribeSecurityGroups"
        ]
        Resource = "*"
      },
      {
        Effect = "Allow"
        Action = "iam:PassRole"
        Resource = [
          aws_iam_role.ecs_task_execution.arn,
          aws_iam_role.ecs_task.arn
        ]
      }
    ]
  })
}

# --- CloudWatch Logs (保持期間3日で課金最小化) ---
resource "aws_cloudwatch_log_group" "ecs" {
  name              = "/ecs/${var.app_name}"
  retention_in_days = 3
}

# --- ECS Task Execution Role ---
resource "aws_iam_role" "ecs_task_execution" {
  name = "${var.app_name}-ecs-task-execution-role"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Principal = {
          Service = "ecs-tasks.amazonaws.com"
        }
        Action = "sts:AssumeRole"
      }
    ]
  })
}

resource "aws_iam_role_policy_attachment" "ecs_task_execution" {
  role       = aws_iam_role.ecs_task_execution.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
}

# --- ECS Task Role (Redis サイドカーから S3 スナップショットへアクセス) ---
resource "aws_iam_role" "ecs_task" {
  name = "${var.app_name}-ecs-task-role"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Principal = {
          Service = "ecs-tasks.amazonaws.com"
        }
        Action = "sts:AssumeRole"
      }
    ]
  })
}

resource "aws_iam_role_policy" "ecs_task_s3" {
  name = "${var.app_name}-ecs-task-s3"
  role = aws_iam_role.ecs_task.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Action = [
          "s3:GetObject",
          "s3:PutObject"
        ]
        Resource = "${aws_s3_bucket.redis_snapshot.arn}/redis/*"
      },
      {
        Effect   = "Allow"
        Action   = "s3:ListBucket"
        Resource = aws_s3_bucket.redis_snapshot.arn
        Condition = {
          StringLike = {
            "s3:prefix" = ["redis/*"]
          }
        }
      }
    ]
  })
}

# --- Security Group (インバウンド全閉鎖・アウトバウンドのみ許可) ---
resource "aws_security_group" "ecs_task" {
  name        = "${var.app_name}-ecs-sg"
  description = "Allow outbound only for Fargate task with cloudflared"
  vpc_id      = aws_vpc.main.id

  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }
}

# --- ECS Cluster ---
resource "aws_ecs_cluster" "main" {
  name = "${var.app_name}-cluster"
}

# --- ECS Task Definition (redis + mail-viewer + cloudflared sidecar) ---
resource "aws_ecs_task_definition" "app" {
  family                   = var.app_name
  network_mode             = "awsvpc"
  requires_compatibilities = ["FARGATE"]
  cpu                      = var.task_cpu
  memory                   = var.task_memory
  execution_role_arn       = aws_iam_role.ecs_task_execution.arn
  task_role_arn            = aws_iam_role.ecs_task.arn

  container_definitions = jsonencode([
    {
      name        = "redis"
      image       = "${aws_ecr_repository.redis.repository_url}:latest"
      essential   = true
      stopTimeout = 60
      environment = [
        { name = "REDIS_S3_BUCKET", value = aws_s3_bucket.redis_snapshot.id },
        { name = "REDIS_S3_KEY", value = "redis/dump.rdb" },
        { name = "AWS_DEFAULT_REGION", value = var.aws_region }
      ]
      healthCheck = {
        command     = ["CMD-SHELL", "redis-cli ping | grep -q PONG"]
        interval    = 5
        timeout     = 3
        retries     = 5
        startPeriod = 10
      }
      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = aws_cloudwatch_log_group.ecs.name
          "awslogs-region"        = var.aws_region
          "awslogs-stream-prefix" = "redis"
        }
      }
    },
    {
      name        = var.app_name
      image       = "${aws_ecr_repository.app.repository_url}:latest"
      essential   = true
      stopTimeout = 20
      dependsOn = [
        {
          containerName = "redis"
          condition     = "HEALTHY"
        }
      ]
      portMappings = [
        {
          containerPort = 8080
          protocol      = "tcp"
        }
      ]
      environment = concat(
        [
          { name = "TZ", value = "Asia/Tokyo" },
          { name = "CACHE_TYPE", value = "redis" },
          { name = "SESSION_STORE_TYPE", value = "none" },
          { name = "REDIS_HOST", value = "localhost" },
          { name = "REDIS_PORT", value = "6379" }
        ],
        var.imap_host != "" ? [{ name = "IMAP_HOST", value = var.imap_host }] : [],
        var.imap_dmarc_support_date != "" ? [{ name = "IMAP_DMARC_SUPPORT_DATE", value = var.imap_dmarc_support_date }] : [],
        var.imap_folder_archive_patterns != "" ? [{ name = "IMAP_FOLDER_ARCHIVE_PATTERNS", value = var.imap_folder_archive_patterns }] : [],
        var.smtp_host != "" ? [{ name = "SMTP_HOST", value = var.smtp_host }] : [],
        var.smtp_port != "" ? [{ name = "SMTP_PORT", value = var.smtp_port }] : [],
        var.auto_stop_seconds != "" && var.auto_stop_seconds != "0" ? [{ name = "AUTO_STOP_SECONDS", value = var.auto_stop_seconds }] : []
      )
      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = aws_cloudwatch_log_group.ecs.name
          "awslogs-region"        = var.aws_region
          "awslogs-stream-prefix" = "app"
        }
      }
    },
    {
      # image は 2026.12.2（更新時はダイジェストとこの版表記を手動で揃える）
      name      = "cloudflared"
      image     = "cloudflare/cloudflared@sha256:1984c699f48667554b8249e4f4953bf3d217ec20a9f6974a3770fb79712087e4"
      essential = true
      command   = ["tunnel", "--no-autoupdate", "--url", "http://localhost:8080"]
      logConfiguration = {
        logDriver = "awslogs"
        options = {
          "awslogs-group"         = aws_cloudwatch_log_group.ecs.name
          "awslogs-region"        = var.aws_region
          "awslogs-stream-prefix" = "cloudflared"
        }
      }
    }
  ])
}

# --- Quick Tunnel URL メール通知 (CloudWatch Logs -> Lambda -> SNS) ---
resource "aws_sns_topic" "tunnel_url" {
  count = var.notification_email != "" ? 1 : 0
  name  = "${var.app_name}-tunnel-url"
}

resource "aws_sns_topic_subscription" "tunnel_url_email" {
  count     = var.notification_email != "" ? 1 : 0
  topic_arn = aws_sns_topic.tunnel_url[0].arn
  protocol  = "email"
  endpoint  = var.notification_email
}

data "archive_file" "tunnel_notifier" {
  count       = var.notification_email != "" ? 1 : 0
  type        = "zip"
  source_file = "${path.module}/lambda/notify_tunnel_url.py"
  output_path = "${path.module}/lambda/notify_tunnel_url.zip"
}

resource "aws_iam_role" "tunnel_notifier" {
  count = var.notification_email != "" ? 1 : 0
  name  = "${var.app_name}-tunnel-notifier-role"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Principal = {
          Service = "lambda.amazonaws.com"
        }
        Action = "sts:AssumeRole"
      }
    ]
  })
}

resource "aws_iam_role_policy_attachment" "tunnel_notifier_basic" {
  count      = var.notification_email != "" ? 1 : 0
  role       = aws_iam_role.tunnel_notifier[0].name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AWSLambdaBasicExecutionRole"
}

resource "aws_iam_role_policy" "tunnel_notifier_sns" {
  count = var.notification_email != "" ? 1 : 0
  name  = "${var.app_name}-tunnel-notifier-sns"
  role  = aws_iam_role.tunnel_notifier[0].id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect   = "Allow"
        Action   = "sns:Publish"
        Resource = aws_sns_topic.tunnel_url[0].arn
      }
    ]
  })
}

resource "aws_cloudwatch_log_group" "tunnel_notifier" {
  count             = var.notification_email != "" ? 1 : 0
  name              = "/aws/lambda/${var.app_name}-tunnel-notifier"
  retention_in_days = 3
}

resource "aws_lambda_function" "tunnel_notifier" {
  count            = var.notification_email != "" ? 1 : 0
  function_name    = "${var.app_name}-tunnel-notifier"
  role             = aws_iam_role.tunnel_notifier[0].arn
  handler          = "notify_tunnel_url.handler"
  runtime          = "python3.12"
  filename         = data.archive_file.tunnel_notifier[0].output_path
  source_code_hash = data.archive_file.tunnel_notifier[0].output_base64sha256
  timeout          = 10

  environment {
    variables = {
      SNS_TOPIC_ARN = aws_sns_topic.tunnel_url[0].arn
    }
  }

  depends_on = [aws_cloudwatch_log_group.tunnel_notifier]
}

resource "aws_lambda_permission" "allow_cloudwatch_logs" {
  count         = var.notification_email != "" ? 1 : 0
  statement_id  = "AllowExecutionFromCloudWatchLogs"
  action        = "lambda:InvokeFunction"
  function_name = aws_lambda_function.tunnel_notifier[0].function_name
  principal     = "logs.${var.aws_region}.amazonaws.com"
  source_arn    = "${aws_cloudwatch_log_group.ecs.arn}:*"
}

resource "aws_cloudwatch_log_subscription_filter" "tunnel_url" {
  count           = var.notification_email != "" ? 1 : 0
  name            = "${var.app_name}-tunnel-url-filter"
  log_group_name  = aws_cloudwatch_log_group.ecs.name
  filter_pattern  = "?\"trycloudflare.com\" ?\"Auto-stopping container after\""
  destination_arn = aws_lambda_function.tunnel_notifier[0].arn

  depends_on = [aws_lambda_permission.allow_cloudwatch_logs]
}
