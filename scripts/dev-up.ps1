$ErrorActionPreference = "Stop"

$RootDir = Split-Path -Parent $PSScriptRoot
Set-Location $RootDir

if (-not (Test-Path ".env")) {
    Write-Error "Missing .env file in $RootDir. Copy .env.example to .env and set local values first."
    exit 1
}

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    Write-Error "Docker CLI not found. Install Docker Desktop (with Docker Compose v2) and ensure it is running."
    exit 1
}

Write-Host "Starting TaskForge infrastructure (PostgreSQL, Redis, Kafka, Kafka UI)..."
docker compose -f infrastructure/docker-compose.yml --env-file .env up -d

Write-Host "Infrastructure status:"
docker compose -f infrastructure/docker-compose.yml --env-file .env ps
