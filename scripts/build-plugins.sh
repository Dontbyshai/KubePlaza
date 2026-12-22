#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
SERVER_DIR="${ROOT_DIR}/server"

if ! command -v mvn >/dev/null 2>&1; then
  echo "❌ Maven (mvn) est requis pour compiler les plugins."
  exit 1
fi

if [ ! -d "${SERVER_DIR}/plugins" ]; then
  echo "❌ Lance d'abord ./scripts/setup.sh (et démarre le serveur une fois pour générer server/cache/patched_1.8.8.jar)."
  exit 1
fi

PATCHED_JAR="${SERVER_DIR}/cache/patched_1.8.8.jar"
if [ ! -f "${PATCHED_JAR}" ]; then
  echo "⚠️  ${PATCHED_JAR} introuvable : démarre le serveur une première fois avec ./scripts/start.sh pour que PandaSpigot génère le cache."
  exit 1
fi

echo "🔨 Compilation de ShaiHub..."
mvn -q -f "${ROOT_DIR}/plugins-src/ShaiHub/pom.xml" clean package -Dpandaspigot.jar="${PATCHED_JAR}"
cp "${ROOT_DIR}/plugins-src/ShaiHub/target/ShaiHub-2.0.0.jar" "${SERVER_DIR}/plugins/ShaiHub.jar"

echo "🔨 Compilation de ShaiMinigames..."
mvn -q -f "${ROOT_DIR}/plugins-src/ShaiMinigames/pom.xml" clean package -Dserver.dir="${SERVER_DIR}"
cp "${ROOT_DIR}/plugins-src/ShaiMinigames/target/ShaiMinigames-1.0.0.jar" "${SERVER_DIR}/plugins/ShaiMinigames.jar"

echo "🔨 Compilation de DeACoudre..."
mvn -q -f "${ROOT_DIR}/plugins-src/DeACoudre/pom.xml" clean package
cp "${ROOT_DIR}/plugins-src/DeACoudre/target/DeACoudre-1.1-SHAI.jar" "${SERVER_DIR}/plugins/DeACoudre.jar"

echo "✅ Tous les plugins ont été recompilés et copiés dans ./server/plugins/"
