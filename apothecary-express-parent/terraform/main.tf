provider "aws" {
  region = var.aws_region

  # The AWS CLI stores its login session in the shared config file. Without
  # this the provider only looks for static keys or an IMDS role, and fails
  # with "No valid credential sources found".
  #
  # Do NOT set `profile` here: when a profile is set it takes precedence over
  # AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY in the environment, so exporting
  # the CLI's session would be silently ignored.
  shared_config_files     = ["/home/ram-pranai-teja/.aws/config"]
  shared_credentials_files = ["/home/ram-pranai-teja/.aws/credentials"]
}

locals {
  common_tags = {
    Project     = var.project_name
    Environment = var.environment
    ManagedBy   = "Terraform"
  }

  selected_key_name = var.create_key_pair && var.public_key != "" ? aws_key_pair.deployer[0].key_name : (var.existing_key_name != "" ? var.existing_key_name : null)
  ami_id            = var.ami_id != "" ? var.ami_id : data.aws_ami.ubuntu[0].id
}

# ── Dynamic AMI Discovery (Ubuntu 24.04 LTS Noble Numbat) ───────
data "aws_ami" "ubuntu" {
  count       = var.ami_id == "" ? 1 : 0
  most_recent = true
  owners      = ["099720109477"] # Canonical

  filter {
    name   = "name"
    values = ["ubuntu/images/hvm-ssd-gp3/ubuntu-noble-24.04-amd64-server-*"]
  }

  filter {
    name   = "virtualization-type"
    values = ["hvm"]
  }
}

# ── Default VPC & Subnets ──────────────────────────────────────
data "aws_vpc" "default" {
  default = true
}

data "aws_subnets" "default" {
  filter {
    name   = "vpc-id"
    values = [data.aws_vpc.default.id]
  }
}

# ── Security Group ─────────────────────────────────────────────
resource "aws_security_group" "backend_sg" {
  name_prefix = "${var.project_name}-${var.environment}-sg-"
  description = "Security group for Apothecary Express backend EC2 instance"
  vpc_id      = data.aws_vpc.default.id

  # Ingress: SSH restricted to configurable trusted CIDR
  ingress {
    description = "SSH access restricted to trusted CIDR"
    from_port   = 22
    to_port     = 22
    protocol    = "tcp"
    cidr_blocks = [var.trusted_ssh_cidr]
  }

  # Ingress: API Gateway entrypoint for application clients
  ingress {
    description = "API Gateway external access"
    from_port   = 8080
    to_port     = 8080
    protocol    = "tcp"
    cidr_blocks = [var.gateway_ingress_cidr]
  }

  # Ingress: React frontend (nginx), which also reverse-proxies /api to the
  # gateway so a browser only ever needs this one port.
  ingress {
    description = "Frontend (nginx) external access"
    from_port   = var.frontend_port
    to_port     = var.frontend_port
    protocol    = "tcp"
    cidr_blocks = [var.frontend_ingress_cidr]
  }

  # Egress: Full outbound internet connectivity
  egress {
    description = "Allow all outbound traffic for Docker image pulls and external APIs"
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }

  tags = merge(local.common_tags, {
    Name = "${var.project_name}-${var.environment}-sg"
  })

  lifecycle {
    create_before_destroy = true
  }
}

# ── Optional Key Pair Creation ─────────────────────────────────
resource "aws_key_pair" "deployer" {
  count      = var.create_key_pair && var.public_key != "" ? 1 : 0
  key_name   = "${var.project_name}-${var.environment}-key"
  public_key = var.public_key

  tags = merge(local.common_tags, {
    Name = "${var.project_name}-${var.environment}-key"
  })
}

# ── EC2 Backend Instance ───────────────────────────────────────
resource "aws_instance" "backend" {
  ami                         = local.ami_id
  instance_type               = var.instance_type
  subnet_id                   = tolist(data.aws_subnets.default.ids)[0]
  vpc_security_group_ids      = [aws_security_group.backend_sg.id]
  key_name                    = local.selected_key_name
  associate_public_ip_address = true

  root_block_device {
    volume_size           = var.root_volume_size
    volume_type           = "gp3"
    delete_on_termination = true
    encrypted             = true

    tags = merge(local.common_tags, {
      Name = "${var.project_name}-${var.environment}-root-volume"
    })
  }

  user_data = file("${path.module}/user-data.sh")

  tags = merge(local.common_tags, {
    Name = "${var.project_name}-${var.environment}-backend"
  })
}
