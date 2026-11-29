output "instance_id" {
  description = "EC2 Instance ID of the backend server"
  value       = aws_instance.backend.id
}

output "public_ip" {
  description = "Public IPv4 address of the EC2 instance"
  value       = aws_instance.backend.public_ip
}

output "public_dns" {
  description = "Public DNS hostname of the EC2 instance"
  value       = aws_instance.backend.public_dns
}

output "api_gateway_url" {
  description = "External URL for the API Gateway entry point"
  value       = "http://${aws_instance.backend.public_ip}:8080"
}

output "frontend_url" {
  description = "External URL for the React frontend. nginx serves the SPA and reverse-proxies /api to the API Gateway, so this single URL is enough for a browser."
  value       = "http://${aws_instance.backend.public_ip}:${var.frontend_port}"
}

output "security_group_id" {
  description = "ID of the backend security group"
  value       = aws_security_group.backend_sg.id
}

output "ssh_connection_command" {
  description = "Command to SSH into the instance using your private key"
  value       = "ssh -i <path-to-your-key.pem> ubuntu@${aws_instance.backend.public_ip}"
}

output "eureka_dashboard_tunnel_command" {
  description = "Secure SSH port-forwarding command to view Eureka dashboard locally without exposing port 8761 to the public internet"
  value       = "ssh -i <path-to-your-key.pem> -L 8761:localhost:8761 ubuntu@${aws_instance.backend.public_ip}"
}
