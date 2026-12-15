#!/usr/bin/env sh
# Starts the backend for the Playwright suite (IMP-09): local profile (fake local-only secrets), AI off,
# rate limits off, a tiny free favourites limit so the limit is reachable in one test, mail unreachable
# (verification tokens are read from the database instead). Needs `docker compose up -d postgres meilisearch`
# a built jar (`mvn -B -DskipTests package`). Run from the repository root.
set -e
export SPRING_PROFILES_ACTIVE=local
export AI_ENABLED=false
export RATE_LIMIT_ENABLED=false
export RATE_LIMIT_FORWARDED_HOPS=0
export FREE_FAVORITES_LIMIT=1
export FRONTEND_URL="${E2E_FRONTEND_URL:-http://localhost:4173}"
# A separate database, so the suite never touches local development data.
docker compose exec -T postgres psql -U postgres -tAc "SELECT 1 FROM pg_database WHERE datname='couple_movie_e2e'" | grep -q 1 \
  || docker compose exec -T postgres psql -U postgres -c "CREATE DATABASE couple_movie_e2e"
export DATASOURCE_URL=jdbc:postgresql://localhost:5432/couple_movie_e2e
export MAIL_HOST=localhost
export MAIL_PORT=2525
exec java -jar target/couple-movie-1.0.0.jar
