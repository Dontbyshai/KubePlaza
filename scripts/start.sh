#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
SERVER_DIR="${ROOT_DIR}/server"
RAM_MIN="${RAM_MIN:-512M}"
RAM_MAX="${RAM_MAX:-768M}"

if [ ! -f "${SERVER_DIR}/pandaspigot.jar" ]; then
  echo "❌ Serveur non installé. Lance d'abord : ./scripts/setup.sh"
  exit 1
fi

echo "🚀 Lancement de KubePlaza (RAM: ${RAM_MIN} -> ${RAM_MAX})..."
cd "${SERVER_DIR}"
exec java   -Xms"${RAM_MIN}" -Xmx"${RAM_MAX}"   -XX:+UseG1GC   -XX:+ParallelRefProcEnabled   -XX:MaxGCPauseMillis=100   -XX:+UnlockExperimentalVMOptions   -XX:+DisableExplicitGC   -XX:G1NewSizePercent=25   -XX:G1MaxNewSizePercent=40   -XX:G1HeapRegionSize=8M   -XX:G1ReservePercent=15   -XX:InitiatingHeapOccupancyPercent=20   -XX:MaxMetaspaceSize=192M   -Dfile.encoding=UTF-8   -jar pandaspigot.jar nogui
