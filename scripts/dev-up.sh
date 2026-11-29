#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

if [[ ! -f .env ]]; then
  echo "Error: Missing .env file in $ROOT_DIR. Copy .env.example to .env first." >&2
  exit 1
fi

if ! command -v docker >/dev/null 2>&1; then
  echo "Error: Docker CLI not found. Install Docker and Docker Compose v2 first." >&2
  exit 1
fi

echo "Starting TaskForge infrastructure (PostgreSQL, Redis, Kafka, Kafka UI)..."
docker compose -f infrastructure/docker-compose.yml --env-file .env up -d

echo "Infrastructure status:"
docker compose -f infrastructure/docker-compose.yml --env-file .env ps
