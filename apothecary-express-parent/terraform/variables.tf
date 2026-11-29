variable "aws_region" {
  description = "AWS deployment region"
  type        = string
  default     = "us-east-1"
}

variable "project_name" {
  description = "Project identifier used in naming resources and resource tags"
  type        = string
  default     = "apothecary-express"
}

variable "environment" {
  description = "Deployment environment (e.g., dev, demo, staging)"
  type        = string
  default     = "dev"
}

variable "instance_type" {
  description = "EC2 instance size. Recommended: t3.large (2 vCPU, 8 GB RAM) to comfortably run 5 Spring Boot Java 21 services + PostgreSQL 16 simultaneously without OOM. Budget alternative: t3.medium (4 GB RAM + swap)."
  type        = string
  default     = "t3.large"
}

variable "root_volume_size" {
  description = "Root EBS storage volume size in GB (gp3). Minimum 20 GB recommended for Docker images, containers, and database volume."
  type        = number
  default     = 25
}

variable "trusted_ssh_cidr" {
  description = "Restricted CIDR block allowed for SSH access on port 22. Default is an RFC 5737 safe documentation CIDR to prevent accidental open access. Replace with your public IP (e.g., '203.0.113.50/32') in terraform.tfvars."
  type        = string
  default     = "203.0.113.0/32"
}

variable "gateway_ingress_cidr" {
  description = "CIDR block permitted to access the API Gateway on port 8080."
  type        = string
  default     = "0.0.0.0/0"
}

variable "frontend_port" {
  description = "Host port the React frontend is published on. The nginx container serves the SPA and reverse-proxies /api to the API Gateway, so this is the only port a browser needs."
  type        = number
  default     = 80
}

variable "frontend_ingress_cidr" {
  description = "CIDR block permitted to access the frontend on frontend_port."
  type        = string
  default     = "0.0.0.0/0"
}

variable "existing_key_name" {
  description = "Name of an existing AWS Key Pair in the specified region. Leave empty if using create_key_pair."
  type        = string
  default     = ""
}

variable "create_key_pair" {
  description = "Whether to create a new AWS Key Pair from public_key variable."
  type        = bool
  default     = false
}

variable "public_key" {
  description = "Public key content (e.g. 'ssh-ed25519 AAA...' or 'ssh-rsa AAA...') if create_key_pair is set to true."
  type        = string
  default     = ""
}

variable "ami_id" {
  description = "Optional explicit AMI ID. If left empty, the latest Ubuntu 24.04 LTS AMI is dynamically looked up via AWS data source."
  type        = string
  default     = ""
}
