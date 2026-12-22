#!/usr/bin/env bash
set -euo pipefail

REPO_SLUG="Dontbyshai/KubePlaza"
VERSION="${1:-v1.0.0}"
BUNDLE_URL="https://github.com/${REPO_SLUG}/releases/download/${VERSION}/server-bundle.tar.gz"
ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
SERVER_DIR="${ROOT_DIR}/server"
TMP_ARCHIVE="/tmp/kubeplaza-server-bundle-${VERSION}.tar.gz"

echo "=========================================="
echo "  KubePlaza — Installation automatique"
echo "=========================================="

if ! command -v java >/dev/null 2>&1; then
  echo "❌ Java n'est pas installé. Installe Java 17 ou 21 (OpenJDK) puis relance ce script."
  exit 1
fi

if [ -d "${SERVER_DIR}" ] && [ -f "${SERVER_DIR}/pandaspigot.jar" ]; then
  echo "ℹ️  Le dossier ./server existe déjà."
  read -r -p "Veux-tu écraser et retélécharger le bundle ? (o/N) " ans
  if [[ ! "${ans}" =~ ^[oOyY]$ ]]; then
    echo "Installation annulée."
    exit 0
  fi
fi

mkdir -p "${SERVER_DIR}"
echo "⬇️  Téléchargement de KubePlaza ${VERSION} depuis GitHub Releases..."
if command -v curl >/dev/null 2>&1; then
  curl -fL --progress-bar "${BUNDLE_URL}" -o "${TMP_ARCHIVE}"
elif command -v wget >/dev/null 2>&1; then
  wget -O "${TMP_ARCHIVE}" "${BUNDLE_URL}"
else
  echo "❌ Installe curl ou wget pour télécharger le bundle."
  exit 1
fi

echo "📦 Extraction dans ${SERVER_DIR}..."
tar -xzf "${TMP_ARCHIVE}" -C "${SERVER_DIR}"
rm -f "${TMP_ARCHIVE}"

chmod +x "${ROOT_DIR}/scripts/start.sh" "${ROOT_DIR}/scripts/build-plugins.sh"

echo ""
echo "✅ KubePlaza est prêt !"
echo "   Lance le serveur avec : ./scripts/start.sh"
echo "   Port par défaut       : 25565 (TCP)"
echo "   Pour te mettre OP     : op TonPseudo (dans la console)"
