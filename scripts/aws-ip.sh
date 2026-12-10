#!/bin/sh
# Usage: scripts/aws-ip.sh <service-name>  -> prints public IP of the running Fargate task
SERVICE="$1"
CLUSTER="${CLUSTER:-vth-cluster}"
REGION="${AWS_REGION:-eu-north-1}"

TASK=$(aws ecs list-tasks --cluster "$CLUSTER" --service-name "$SERVICE" --region "$REGION" --query "taskArns[0]" --output text)
if [ -z "$TASK" ] || [ "$TASK" = "None" ]; then
  echo "no running task for $SERVICE" >&2
  exit 1
fi

ENI=$(aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$TASK" --region "$REGION" --query "tasks[0].attachments[0].details[?name==\`networkInterfaceId\`].value" --output text)
aws ec2 describe-network-interfaces --network-interface-ids "$ENI" --region "$REGION" --query "NetworkInterfaces[0].Association.PublicIp" --output text
