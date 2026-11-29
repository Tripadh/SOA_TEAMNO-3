#!/bin/bash
set -euo pipefail

# Redirect stdout and stderr to both /var/log/user-data.log and the system console
exec > >(tee -a /var/log/user-data.log | logger -t user-data -s 2>/dev/console) 2>&1

echo "=================================================="
echo "Apothecary Express – Backend Server Bootstrap"
echo "Timestamp: $(date -u '+%Y-%m-%dT%H:%M:%SZ')"
echo "=================================================="

# 1. Update package lists and install basic system utilities
export DEBIAN_FRONTEND=noninteractive
apt-get update -y
apt-get install -y --no-install-recommends \
    ca-certificates \
    curl \
    gnupg \
    lsb-release \
    git \
    jq \
    ufw \
    unzip \
    htop

# 2. Configure 4GB Swap Space for JVM microservice stability
if [ ! -f /swapfile ]; then
    echo "Allocating 4GB swap file..."
    fallocate -l 4G /swapfile || dd if=/dev/zero of=/swapfile bs=1M count=4096
    chmod 600 /swapfile
    mkswap /swapfile
    swapon /swapfile
    echo '/swapfile none swap sw 0 0' >> /etc/fstab
    sysctl vm.swappiness=10
    echo 'vm.swappiness=10' >> /etc/sysctl.conf
    echo "Swap space configured successfully."
fi

# 3. Add Docker official GPG key and repository
echo "Setting up Docker official repository..."
install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg | gpg --dearmor -o /etc/apt/keyrings/docker.gpg
chmod a+r /etc/apt/keyrings/docker.gpg

echo \
  "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/ubuntu \
  $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | \
  tee /etc/apt/sources.list.d/docker.list > /dev/null

# 4. Install Docker Engine and Docker Compose plugin
echo "Installing Docker CE and Compose plugin..."
apt-get update -y
apt-get install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin

# 5. Enable Docker service and assign permissions to ubuntu user
systemctl enable --now docker
usermod -aG docker ubuntu

# 6. Verify installations
echo "Installed versions:"
docker --version
docker compose version
git --version

echo "=================================================="
echo "Bootstrap complete. Server ready for deployment."
echo "=================================================="
