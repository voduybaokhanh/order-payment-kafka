#!/usr/bin/env bash
# Run Maven in a JDK 21 container so no local JDK/Maven is needed. Needs Docker only.
# The host docker.sock is mounted (and the host network used) so Testcontainers can start
# sibling Postgres/Kafka containers. Usage: scripts/mvn-docker.sh clean test
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
sock=/var/run/docker.sock
[[ -S $sock ]] || { echo "mvn-docker: $sock not found, is Docker running?" >&2; exit 1; }
docker volume create orderflow-m2 >/dev/null
# Named volumes are created root-owned; make the cache writable for the non-root user below.
docker run --rm -v orderflow-m2:/m2 alpine chmod 777 /m2
exec docker run --rm --network host \
  -u "$(id -u):$(id -g)" --group-add "$(stat -c %g "$sock")" \
  -v "$sock:$sock" -v orderflow-m2:/m2 -e HOME=/tmp \
  -v "$root:/src" -w /src \
  maven:3.9-eclipse-temurin-21 mvn -B -Dmaven.repo.local=/m2/repository "$@"
