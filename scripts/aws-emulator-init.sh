#!/bin/sh
# One-shot: create the S3 bucket and SQS queues on the AWS Emulator, then publish its CA/truststore
# to /certs (the emulator writes them 0600 under its own uid, which the Java services cannot read).
# Runs in the emulator's network namespace: its self-signed cert is only valid for localhost / 127.0.0.1.
set -eu

BUCKET="${RECEIPTS_BUCKET:-orderflow-receipts}"
QUEUE="${RECEIPT_QUEUE:-receipt-ready}"
DLQ="${QUEUE}-dlq"
EMU_DIR=/emu-home/.aws/emulator/9297

export AWS_ENDPOINT_URL=https://127.0.0.1:9297
export AWS_CA_BUNDLE="$EMU_DIR/ca.pem"
export AWS_REGION=us-east-1

aws s3api create-bucket --bucket "$BUCKET" >/dev/null
aws sqs create-queue --queue-name "$DLQ" >/dev/null
DLQ_URL=$(aws sqs get-queue-url --queue-name "$DLQ" --query QueueUrl --output text)
DLQ_ARN=$(aws sqs get-queue-attributes --queue-url "$DLQ_URL" --attribute-names QueueArn --query Attributes.QueueArn --output text)
aws sqs create-queue --queue-name "$QUEUE" \
  --attributes "{\"RedrivePolicy\":\"{\\\"deadLetterTargetArn\\\":\\\"$DLQ_ARN\\\",\\\"maxReceiveCount\\\":\\\"3\\\"}\"}" >/dev/null

cp "$EMU_DIR/truststore.p12" "$EMU_DIR/ca.pem" /certs/
chmod 644 /certs/truststore.p12 /certs/ca.pem

echo "ready: s3://$BUCKET, sqs $QUEUE (redrive 3 -> $DLQ)"
