#!/bin/bash
# Скрипт создания Kafka-топиков для Finance App
# Запускается как init-контейнер в docker-compose
# Контейнер kafka-init стартует после healthcheck Kafka (depends_on: condition: service_healthy)

set -e

BOOTSTRAP_SERVER="kafka:29092"

echo "=== Создание Kafka-топиков ==="

kafka-topics --create --if-not-exists \
  --bootstrap-server "$BOOTSTRAP_SERVER" \
  --topic market-data.quotes \
  --partitions 3 \
  --replication-factor 1 \
  --config cleanup.policy=compact

kafka-topics --create --if-not-exists \
  --bootstrap-server "$BOOTSTRAP_SERVER" \
  --topic market-data.instruments \
  --partitions 1 \
  --replication-factor 1 \
  --config cleanup.policy=compact

kafka-topics --create --if-not-exists \
  --bootstrap-server "$BOOTSTRAP_SERVER" \
  --topic market-data.currencies \
  --partitions 1 \
  --replication-factor 1 \
  --config cleanup.policy=compact

echo "=== Топики созданы ==="
kafka-topics --list --bootstrap-server "$BOOTSTRAP_SERVER"
