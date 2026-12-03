#!/usr/bin/env bash
set -euo pipefail
for topic in transfer.events account.status.changed user.lifecycle.events user.verification.requested; do
  retention=604800000
  if [[ "$topic" == user.verification.requested ]]; then retention=300000; fi
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 --create --if-not-exists --topic "$topic" --partitions 1 --replication-factor 1
  /opt/kafka/bin/kafka-configs.sh --bootstrap-server kafka:29092 --entity-type topics --entity-name "$topic" --alter --add-config "retention.ms=$retention"
done
