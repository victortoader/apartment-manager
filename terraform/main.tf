terraform {
  required_version = ">= 1.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
  }
}

provider "aws" {
  region = var.aws_region
}

data "aws_ami" "ubuntu" {
  most_recent = true
  owners      = ["099720109477"]

  filter {
    name   = "name"
    values = ["ubuntu/images/hvm-ssd-gp3/ubuntu-noble-24.04-amd64-server-*"]
  }

  filter {
    name   = "virtualization-type"
    values = ["hvm"]
  }
}

data "aws_vpc" "default" {
  default = true
}

resource "aws_key_pair" "deployer" {
  count      = var.ssh_public_key != "" ? 1 : 0
  key_name   = "${var.project_name}-deployer-${var.environment}"
  public_key = var.ssh_public_key
}

resource "aws_security_group" "app" {
  name        = "${var.project_name}-sg-${var.environment}"
  description = "Security group for apartment manager EC2"
  vpc_id      = data.aws_vpc.default.id

  ingress {
    from_port   = 22
    to_port     = 22
    protocol    = "tcp"
    cidr_blocks = ["3.120.181.40/29"]
    description = "EC2 Instance Connect"
  }

  dynamic "ingress" {
    for_each = var.ssh_public_key != "" ? [1] : []
    content {
      from_port   = 22
      to_port     = 22
      protocol    = "tcp"
      cidr_blocks = [var.ssh_cidr]
      description = "SSH"
    }
  }

  ingress {
    from_port   = 80
    to_port     = 80
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
    description = "HTTP"
  }

  ingress {
    from_port   = 443
    to_port     = 443
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
    description = "HTTPS"
  }

  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = {
    Name = "${var.project_name}-sg-${var.environment}"
  }
}

resource "aws_iam_role" "ec2_role" {
  name = "${var.project_name}-ec2-role-${var.environment}"

  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Action = "sts:AssumeRole"
      Effect = "Allow"
      Principal = {
        Service = "ec2.amazonaws.com"
      }
    }]
  })

  tags = {
    Name = "${var.project_name}-ec2-role-${var.environment}"
  }
}

resource "aws_iam_role_policy" "ssm_read" {
  name = "${var.project_name}-ssm-read-${var.environment}"
  role = aws_iam_role.ec2_role.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect   = "Allow"
      Action   = "ssm:GetParameter"
      Resource = "arn:aws:ssm:*:*:parameter/${var.ssm_prefix}/*"
      }, {
      Effect   = "Allow"
      Action   = "ssm:GetParameter"
      Resource = "arn:aws:ssm:*:*:parameter/${var.ssm_prefix}"
    }]
  })
}

data "aws_caller_identity" "current" {}

# Bill extraction: the backend sends uploaded bills / proofs of payment to Amazon Nova 2 Lite on Bedrock.
# The app calls the EU inference profile, which may run the request in any region of that geography, so the
# model permission is needed in those regions too; the condition ties it to this one profile.
resource "aws_iam_role_policy" "bedrock_invoke" {
  name = "${var.project_name}-bedrock-invoke-${var.environment}"
  role = aws_iam_role.ec2_role.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid      = "InvokeViaInferenceProfile"
      Effect   = "Allow"
      Action   = "bedrock:InvokeModel"
      Resource = "arn:aws:bedrock:${var.aws_region}:${data.aws_caller_identity.current.account_id}:inference-profile/${var.bedrock_inference_profile}"
      }, {
      Sid      = "InvokeModelBehindTheProfile"
      Effect   = "Allow"
      Action   = "bedrock:InvokeModel"
      Resource = "arn:aws:bedrock:${var.bedrock_destination_regions}::foundation-model/${var.bedrock_model_id}"
      Condition = {
        StringLike = {
          "bedrock:InferenceProfileArn" = "arn:aws:bedrock:${var.aws_region}:${data.aws_caller_identity.current.account_id}:inference-profile/${var.bedrock_inference_profile}"
        }
      }
    }]
  })
}

# Cost guard for Bedrock: an email when the app makes unusually many calls in a day (an upload loop, abuse).
# Only created when alert_email is set; the email subscription must be confirmed once from the AWS mail.
resource "aws_sns_topic" "alerts" {
  count = var.alert_email != "" ? 1 : 0
  name  = "${var.project_name}-alerts-${var.environment}"
}

resource "aws_sns_topic_subscription" "alerts_email" {
  count     = var.alert_email != "" ? 1 : 0
  topic_arn = aws_sns_topic.alerts[0].arn
  protocol  = "email"
  endpoint  = var.alert_email
}

resource "aws_cloudwatch_metric_alarm" "bedrock_invocations" {
  count = var.alert_email != "" ? 1 : 0

  alarm_name          = "${var.project_name}-bedrock-invocations-${var.environment}"
  alarm_description   = "Bedrock calls per day above ${var.bedrock_daily_invocation_alarm}"
  namespace           = "AWS/Bedrock"
  metric_name         = "Invocations"
  dimensions          = { ModelId = var.bedrock_inference_profile }
  statistic           = "Sum"
  period              = 86400
  evaluation_periods  = 1
  threshold           = var.bedrock_daily_invocation_alarm
  comparison_operator = "GreaterThanThreshold"
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_sns_topic.alerts[0].arn]
}

resource "aws_iam_instance_profile" "app" {
  name = "${var.project_name}-profile-${var.environment}"
  role = aws_iam_role.ec2_role.name
}

resource "aws_ssm_parameter" "email_notify_enabled" {
  name        = "/${var.ssm_prefix}/EMAIL_NOTIFY_ENABLED"
  type        = "String"
  value       = var.email_notify_enabled
  description = "Enable email notifications when documents are uploaded"
  overwrite   = true
}

resource "aws_s3_bucket" "uploads_backup" {
  bucket = var.uploads_backup_bucket
}

resource "aws_s3_bucket" "db_backup" {
  bucket = var.db_backup_bucket
}

resource "aws_s3_bucket_versioning" "uploads_backup" {
  bucket = aws_s3_bucket.uploads_backup.id
  versioning_configuration {
    status = "Enabled"
  }
}

resource "aws_s3_bucket_versioning" "db_backup" {
  bucket = aws_s3_bucket.db_backup.id
  versioning_configuration {
    status = "Enabled"
  }
}

# The buckets hold uploaded documents (bills, bank transfers) and database dumps: never public, encrypted at rest,
# and old object versions expire so versioned backups do not grow forever.
locals {
  backup_buckets = {
    uploads = aws_s3_bucket.uploads_backup.id
    db      = aws_s3_bucket.db_backup.id
  }
}

resource "aws_s3_bucket_public_access_block" "backup" {
  for_each = local.backup_buckets

  bucket                  = each.value
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_s3_bucket_server_side_encryption_configuration" "backup" {
  for_each = local.backup_buckets

  bucket = each.value

  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_lifecycle_configuration" "backup" {
  for_each = local.backup_buckets

  bucket = each.value

  rule {
    id     = "expire-old-versions"
    status = "Enabled"

    filter {}

    noncurrent_version_expiration {
      noncurrent_days = var.backup_noncurrent_version_days
    }

    abort_incomplete_multipart_upload {
      days_after_initiation = 7
    }
  }

  depends_on = [
    aws_s3_bucket_versioning.uploads_backup,
    aws_s3_bucket_versioning.db_backup,
  ]
}

resource "aws_iam_role_policy" "backup_s3" {
  name = "${var.project_name}-backup-s3-${var.environment}"
  role = aws_iam_role.ec2_role.id

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect = "Allow"
      Action = [
        "s3:PutObject",
        "s3:ListBucket"
      ]
      Resource = [
        aws_s3_bucket.uploads_backup.arn,
        aws_s3_bucket.db_backup.arn,
        "${aws_s3_bucket.uploads_backup.arn}/*",
        "${aws_s3_bucket.db_backup.arn}/*"
      ]
    }]
  })
}

resource "aws_instance" "app" {
  ami                         = data.aws_ami.ubuntu.id
  instance_type               = var.instance_type
  key_name                    = var.ssh_public_key != "" ? aws_key_pair.deployer[0].key_name : null
  vpc_security_group_ids      = [aws_security_group.app.id]
  iam_instance_profile        = aws_iam_instance_profile.app.name
  associate_public_ip_address = true

  # The backend runs in a Docker container, one network hop behind the instance. With the default hop limit
  # of 1 the container cannot reach the instance role's credentials (Bedrock calls then fail with
  # "Unable to load credentials"). IMDSv2 stays required.
  metadata_options {
    http_endpoint               = "enabled"
    http_tokens                 = "required"
    http_put_response_hop_limit = 2
  }

  root_block_device {
    volume_size = var.volume_size
    volume_type = "gp3"
  }

  user_data = templatefile("${path.module}/user_data.sh", {
    git_repo_url = var.git_repo_url
    branch       = var.branch
  })

  tags = {
    Name = "${var.project_name}-${var.environment}"
  }
}
