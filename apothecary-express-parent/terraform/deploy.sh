#!/usr/bin/env bash
#
# Deploy the Apothecary Express infrastructure to AWS.
#
#   ./deploy.sh plan     # show what will change, apply nothing
#   ./deploy.sh apply    # create / update the EC2 instance and security group
#
# Credentials come from the AWS CLI's own login session, exported into the
# environment for the duration of the Terraform run. Nothing is hard-coded
# here and no credential is written to disk.
#
# Note on the Terraform provider: it deliberately does NOT set `profile`.
# When a profile is set it takes precedence over AWS_ACCESS_KEY_ID /
# AWS_SECRET_ACCESS_KEY, which would silently ignore the exported session.
set -euo pipefail

cd "$(dirname "$0")"

ACTION="${1:-plan}"

if ! aws sts get-caller-identity >/dev/null 2>&1; then
  echo "The AWS CLI is not authenticated. Run 'aws configure' or 'aws sso login' first." >&2
  exit 1
fi

eval "$(aws configure export-credentials --profile default 2>/dev/null \
  | python3 -c 'import json,sys
d=json.load(sys.stdin)
print("export AWS_ACCESS_KEY_ID=%s" % d["AccessKeyId"])
print("export AWS_SECRET_ACCESS_KEY=%s" % d["SecretAccessKey"])
if d.get("SessionToken"): print("export AWS_SESSION_TOKEN=%s" % d["SessionToken"])')"

if [ -z "${AWS_ACCESS_KEY_ID:-}" ]; then
  echo "Could not export a session from the AWS CLI." >&2
  exit 1
fi

case "$ACTION" in
  plan)
    terraform plan -no-color -input=false
    ;;
  apply)
    terraform plan -no-color -input=false -out=tfplan
    terraform apply -no-color -input=false tfplan
    rm -f tfplan
    echo
    echo "Infrastructure applied. Outputs:"
    terraform output -no-color
    ;;
  *)
    echo "usage: $0 [plan|apply]" >&2
    exit 1
    ;;
esac
