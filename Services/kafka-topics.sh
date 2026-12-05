#!/usr/bin/env bash
set -euo pipefail
for topic in account.movements.created transfer.events account.status.changed user.lifecycle.events user.verification.requested; do
  retention=604800000
  partitions=2
  if [[ "$topic" == user.verification.requested ]]; then retention=300000; partitions=1; fi
  if [[ "$topic" == user.lifecycle.events ]]; then partitions=1; fi
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 --create --if-not-exists --topic "$topic" --partitions "$partitions" --replication-factor 1
  current=$(/opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 --describe --topic "$topic" | awk '/PartitionCount:/{for(i=1;i<=NF;i++) if($i=="PartitionCount:") print $(i+1)}')
  if (( current < partitions )); then
    /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 --alter --topic "$topic" --partitions "$partitions"
  fi
  /opt/kafka/bin/kafka-configs.sh --bootstrap-server kafka:29092 --entity-type topics --entity-name "$topic" --alter --add-config "retention.ms=$retention,segment.ms=60000"
done
