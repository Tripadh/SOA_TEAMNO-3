# Apothecary Express – AWS Terraform Infrastructure

Terraform configuration to provision an AWS EC2 host for the Apothecary Express backend microservices stack.

---

## 1. Purpose

This module provisions an isolated, single-host AWS EC2 environment tailored to run the backend Docker Compose stack:
- **Eureka Server** (Service Registry)
- **API Gateway** (Single external entry point on port 8080)
- **Auth Service** (Internal microservice)
- **Medicine Service** (Internal microservice)
- **Order Service** (Internal microservice with Razorpay and Delivery flows)
- **PostgreSQL 16** (Internal database with `auth_db`, `medicine_db`, `order_db`)

Frontend (React/Vite) is intentionally excluded.

---

## 2. Architecture & Security Model

```
                    Internet
                       │
          ┌────────────┴────────────┐
          │                         │
     Port 22 (SSH)            Port 8080 (HTTP)
[Trusted CIDR only]         [0.0.0.0/0 - Gateway]
          │                         │
          ▼                         ▼
┌───────────────────────────────────────────────────────────┐
│ AWS EC2 (Ubuntu 24.04 LTS, Docker CE + Compose Plugin)   │
│                                                           │
│  [API Gateway :8080]                                      │
│         │                                                 │
│         ├──> [Eureka Server :8761] (Internal)             │
│         ├──> [Auth Service :8081]  (Internal)             │
│         ├──> [Medicine Service :8082] (Internal)          │
│         └──> [Order Service :8083] (Internal)             │
│                     │                                     │
│                     └──> [PostgreSQL 16 :5432] (Internal) │
│                                                           │
│  Docker Bridge Network: apothecary-net                    │
│  Persistent Storage: Docker named volume pg_data          │
└───────────────────────────────────────────────────────────┘
```

### Security Principles Enforced
- **Port 22 (SSH):** Strictly restricted to `trusted_ssh_cidr` (your public IP). Never open to `0.0.0.0/0` by default.
- **Port 8080 (API Gateway):** The **only** public entry point for API clients and demo access.
- **Internal Microservices & Database:** Ports `5432` (PostgreSQL), `8761` (Eureka), `8081` (Auth), `8082` (Medicine), and `8083` (Order) are **not exposed** in the Security Group. They communicate securely over the Docker bridge network.
- **Outbound Egress:** Full outbound internet access is allowed for OS updates, Docker image downloads, and outbound HTTPS calls to the Razorpay API (`api.razorpay.com:443`).
- **No Hardcoded Secrets:** AWS credentials, JWT secrets, database passwords, and Razorpay API keys are not stored in Terraform files.

---

## 3. EC2 Instance Sizing Analysis

| Component | Minimum RSS RAM | Recommended RAM | Notes |
|---|---|---|---|
| OS (Ubuntu 24.04 LTS) + systemd + kernel | ~400 MB | ~600 MB | Base system overhead |
| Docker Daemon + containerd | ~150 MB | ~250 MB | Container runtime |
| Eureka Server (Spring Boot 3.2 / Java 21) | ~350 MB | ~450 MB | JVM runtime |
| API Gateway (Spring Cloud Gateway / Netty) | ~350 MB | ~450 MB | Reactive event-loop JVM |
| Auth Service (Spring Boot 3.2 / Tomcat) | ~400 MB | ~550 MB | JWT + DB pool |
| Medicine Service (Spring Boot 3.2 / Tomcat) | ~400 MB | ~550 MB | JPA / Hibernate + DB pool |
| Order Service (Spring Boot 3.2 / Tomcat) | ~450 MB | ~650 MB | OpenFeign + Razorpay client + JPA |
| PostgreSQL 16 (Alpine container) | ~150 MB | ~300 MB | Shared buffers + 3 active databases |
| **Total Stack Requirement** | **~2.7 GB** | **~3.9 GB** | Peak under startup/load |

### Sizing Recommendation
- **`t2.micro` (1 GB) / `t3.small` (2 GB):** **Cannot run this stack.** The Linux OOM killer will terminate JVMs or PostgreSQL during startup.
- **`t3.medium` (2 vCPU, 4 GB RAM):** Minimum viable option when paired with the 4GB swap configured in `user-data.sh`. Cost: ~$0.0416/hr (~$1.00/day).
- **`t3.large` (2 vCPU, 8 GB RAM) — DEFAULT:** Recommended sweet spot. Provides 8 GB physical RAM + 4 GB swap. Runs all 6 containers comfortably with zero OOM risk and fast JVM startup. Cost: ~$0.0832/hr (~$2.00/day on-demand; clean up when finished).
- **Disk:** 25 GB gp3 root volume provides ample storage for Ubuntu 24.04, Docker image layers, and PostgreSQL persistent data ($0.08/GB-month = ~$2.00/month).

---

## 4. Prerequisites

1. **Terraform CLI:** `>= 1.5.0` installed locally (`terraform version`).
2. **AWS CLI:** `>= 2.0` installed locally (`aws --version`).
3. **AWS IAM Credentials:** Configured with permissions for EC2, VPC, and Security Groups.
4. **SSH Key Pair:** An AWS Key Pair in your target region, or an OpenSSH public key file.

---

## 5. AWS Authentication Setup

Configure AWS CLI credentials:

```bash
aws configure
# Enter:
# AWS Access Key ID: <your-access-key-id>
# AWS Secret Access Key: <your-secret-access-key>
# Default region name: us-east-1
# Default output format: json
```

Verify your identity:

```bash
aws sts get-caller-identity
```

---

## 6. Configuration Steps

1. Change directory to the Terraform folder:
   ```bash
   cd apothecary-express-parent/terraform
   ```

2. Copy the example variables file:
   ```bash
   cp terraform.tfvars.example terraform.tfvars
   ```

3. Find your current public IP address:
   ```bash
   curl -s https://checkip.amazonaws.com
   ```

4. Edit `terraform.tfvars`:
   - Set `trusted_ssh_cidr = "<your-ip>/32"`.
   - Set `existing_key_name = "<your-aws-key-pair-name>"`.
   - (Optional) Customize `aws_region` or `instance_type`.

---

## 7. Step-by-Step Terraform Commands

### Step A: Initialize Terraform
Downloads the AWS provider plugin:
```bash
terraform init
```

### Step B: Format Check
Ensures code adheres to standard HCL formatting:
```bash
terraform fmt -check
```

### Step C: Validate Configuration
Verifies syntax, arguments, and variable consistency without contacting AWS:
```bash
terraform validate
```

### Step D: Preview Planned Infrastructure
Generates and displays the execution plan:
```bash
terraform plan
```

#### What `terraform plan` will create:
1. `data.aws_ami.ubuntu`: Discovers the latest official Ubuntu 24.04 LTS AMI.
2. `data.aws_vpc.default`: Identifies your default AWS VPC.
3. `data.aws_subnets.default`: Selects an existing public subnet in the default VPC.
4. `aws_security_group.backend_sg`: Creates the firewall allowing port 22 (SSH from your IP) and port 8080 (Gateway).
5. `aws_instance.backend`: Provisions the `t3.large` EC2 instance, attaches the 25 GB encrypted gp3 EBS root volume, and executes `user-data.sh`.

---

## 8. Deployment and Access (Future Step)

> [!WARNING]
> Do NOT run `terraform apply` until approved by your team or instructor.

When ready to provision:
```bash
terraform apply
```

After provisioning completes, retrieve outputs:
```bash
terraform output
```

### SSH into the EC2 Host
```bash
ssh -i /path/to/your-key.pem ubuntu@<PUBLIC_IP>
```

Verify cloud bootstrap completion:
```bash
# Check cloud-init user-data logs
tail -f /var/log/user-data.log

# Verify Docker and Compose
docker --version
docker compose version
free -h   # Verify 4GB swap space
```

### Accessing Internal Eureka Dashboard Securely
Since port 8761 is not exposed publicly, open an SSH tunnel from your local machine:
```bash
ssh -i /path/to/your-key.pem -L 8761:localhost:8761 ubuntu@<PUBLIC_IP>
```
Open `http://localhost:8761` in your browser to view Eureka Service Discovery.

### Testing API Gateway
```bash
curl http://<PUBLIC_IP>:8080/actuator/health
curl http://<PUBLIC_IP>:8080/api/medicines
```

---

## 9. Cleanup and Cost Avoidance

When done demonstrating or testing, destroy all provisioned AWS resources to eliminate ongoing charges:
```bash
terraform destroy
```
Review the list of resources to be removed and type `yes` to confirm.
