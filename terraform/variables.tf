variable "aws_region" {
  description = "AWS region"
  type        = string
  default     = "eu-north-1"
}

variable "project_name" {
  description = "Project name used for resource naming (tags, IAM, etc.)"
  type        = string
  default     = "TEST-apartment-manager"
}

variable "ssm_prefix" {
  description = "SSM parameter prefix (matches the existing prod params)"
  type        = string
  default     = "apartment-manager"
}

variable "environment" {
  description = "Environment name (e.g. prod, test)"
  type        = string
  default     = "test"
}

variable "instance_type" {
  description = "EC2 instance type"
  type        = string
  default     = "t3.micro"
}

variable "volume_size" {
  description = "Root volume size in GB"
  type        = number
  default     = 15
}

variable "email_notify_enabled" {
  description = "Enable email notifications when documents are uploaded"
  type        = string
  default     = "true"
}

variable "bedrock_inference_profile" {
  description = "Bedrock inference profile the backend calls (the app default is the EU profile, see BEDROCK_MODEL_ID)"
  type        = string
  default     = "eu.amazon.nova-2-lite-v1:0"
}

variable "bedrock_model_id" {
  description = "Bedrock foundation model behind the inference profile"
  type        = string
  default     = "amazon.nova-2-lite-v1:0"
}

variable "bedrock_destination_regions" {
  description = "Region pattern the inference profile may route to (eu-* for the EU profile)"
  type        = string
  default     = "eu-*"
}

variable "backup_noncurrent_version_days" {
  description = "Days after which old versions of backed up objects are deleted"
  type        = number
  default     = 90
}

variable "alert_email" {
  description = "Email for cost alerts (Bedrock call volume). Leave empty to skip the alarm"
  type        = string
  default     = ""
}

variable "bedrock_daily_invocation_alarm" {
  description = "Alarm when the app makes more than this many Bedrock calls in one day"
  type        = number
  default     = 500
}

variable "ssh_public_key" {
  description = "SSH public key for the deployer key pair (leave empty to skip)"
  type        = string
  default     = ""
}

variable "ssh_cidr" {
  description = "CIDR block for SSH access"
  type        = string
  default     = "0.0.0.0/0"
}

variable "git_repo_url" {
  description = "Git repository URL"
  type        = string
  default     = "https://github.com/victortoader/apartment-manager.git"
}

variable "branch" {
  description = "Git branch to deploy"
  type        = string
  default     = "main"
}

variable "uploads_backup_bucket" {
  description = "S3 bucket name for uploads backups"
  type        = string
  default     = "apartment-manager-uploads-backups"
}

variable "db_backup_bucket" {
  description = "S3 bucket name for DB backups"
  type        = string
  default     = "apartment-manager-db-backups"
}
