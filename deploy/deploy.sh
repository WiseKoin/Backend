#!/usr/bin/env bash
# Deploys a published WiseKoin image on the EC2 host and rolls back if it does
# not come up. Usage: deploy.sh <image-reference> <version>
#   image-reference  e.g. user/wisekoin@sha256:... or user/wisekoin:1.0.0
#   version          release version used for SENTRY_RELEASE, e.g. 1.0.0
set -euo pipefail

image="${1:?image reference is required}"
version="${2:?release version is required}"
deploy_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
env_file="${deploy_dir}/.env.production"
compose=(docker compose --env-file "${env_file}" -f "${deploy_dir}/docker-compose.prod.yml")
health_url="http://127.0.0.1:8080/api/auth/login"

if [[ ! -f "${env_file}" ]]; then
  echo "Missing ${env_file}; create it from .env.production.example first." >&2
  exit 1
fi

set_env() {
  local key="$1" value="$2"
  if grep -q "^${key}=" "${env_file}"; then
    sed -i "s|^${key}=.*|${key}=${value}|" "${env_file}"
  else
    printf '%s=%s\n' "${key}" "${value}" >> "${env_file}"
  fi
}

# Any HTTP response (even 405 for GET on a POST route) means Spring is serving.
wait_until_healthy() {
  local code
  for _ in $(seq 1 30); do
    code="$(curl -s -o /dev/null -w '%{http_code}' "${health_url}" || true)"
    if [[ "${code}" != "000" ]]; then
      echo "Application responded with HTTP ${code}."
      return 0
    fi
    sleep 5
  done
  return 1
}

cp "${env_file}" "${env_file}.previous"
set_env DOCKER_IMAGE "${image}"
set_env SENTRY_RELEASE "wisekoin-backend@${version}"

echo "Deploying ${image}"
"${compose[@]}" pull
"${compose[@]}" up -d --remove-orphans

if wait_until_healthy; then
  docker image prune -f >/dev/null
  echo "Deployment of ${version} succeeded."
  exit 0
fi

echo "Application did not respond in time; rolling back." >&2
"${compose[@]}" logs --tail 100 app >&2 || true
mv "${env_file}.previous" "${env_file}"
"${compose[@]}" up -d --remove-orphans
exit 1
