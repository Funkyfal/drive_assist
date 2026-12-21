#!/usr/bin/env bash
# Собирает modehelper.apk и assistapp.apk (с автоматическим versionCode),
# вычитывает реальные versionCode из APK через aapt2 и публикует релиз на Car-Admin-App.
#
# Использование:
#   ./scripts/release.sh --version 1.0.0 --changelog "Первый релиз"
#
# Конфиг (.release.env в корне drive_assist, добавлен в .gitignore):
#   RELEASE_URL=https://smart-geely.duckdns.org
#   RELEASE_TOKEN=ваш_ADMIN_API_TOKEN_из_env_на_сервере
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$(pwd)"

if [ -f "$ROOT/.release.env" ]; then
  # shellcheck disable=SC1091
  source "$ROOT/.release.env"
fi

URL="${RELEASE_URL:-https://smart-geely.duckdns.org}"
TOKEN="${RELEASE_TOKEN:-}"
VERSION=""
CHANGELOG=""
SKIP_BUILD="false"
ACTIVATE="true"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --url) URL="$2"; shift 2 ;;
    --token) TOKEN="$2"; shift 2 ;;
    --version) VERSION="$2"; shift 2 ;;
    --changelog) CHANGELOG="$2"; shift 2 ;;
    --skip-build) SKIP_BUILD="true"; shift ;;
    --no-activate) ACTIVATE="false"; shift ;;
    *) echo "Unknown arg: $1"; exit 1 ;;
  esac
done

if [ -z "$TOKEN" ]; then
  echo "Ошибка: не задан токен. Передайте --token <ADMIN_API_TOKEN> или создайте .release.env:"
  echo "  RELEASE_URL=https://smart-geely.duckdns.org"
  echo "  RELEASE_TOKEN=..."
  exit 1
fi

if [ -d "/opt/homebrew/opt/openjdk@17" ]; then
  export JAVA_HOME="/opt/homebrew/opt/openjdk@17"
  export PATH="$JAVA_HOME/bin:$PATH"
fi
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
AAPT2="$ANDROID_HOME/build-tools/34.0.0/aapt2"
if [ ! -x "$AAPT2" ]; then
  AAPT2="$(ls "$ANDROID_HOME"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)"
fi

if [ "$SKIP_BUILD" != "true" ]; then
  echo "==> Сборка modehelper.apk..."
  bash "$ROOT/modehelper/build-modehelper.sh"
  echo "==> Сборка assistapp.apk..."
  bash "$ROOT/assistapp/build-assistapp.sh"
fi

APP_APK="$ROOT/assistapp/assistapp.apk"
HELPER_APK="$ROOT/modehelper/modehelper.apk"
[ -f "$APP_APK" ] || { echo "Не найден $APP_APK"; exit 1; }
[ -f "$HELPER_APK" ] || { echo "Не найден $HELPER_APK"; exit 1; }

APP_CODE=$("$AAPT2" dump badging "$APP_APK" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" | head -1)
HELPER_CODE=$("$AAPT2" dump badging "$HELPER_APK" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" | head -1)

if [ -z "$VERSION" ]; then
  VERSION="$(date +%Y.%m.%d)-${APP_CODE}"
fi

echo "==> Публикация релиза v${VERSION}"
echo "    URL:         ${URL}"
echo "    assistapp:   versionCode=${APP_CODE} ($(du -h "$APP_APK" | cut -f1))"
echo "    modehelper:  versionCode=${HELPER_CODE} ($(du -h "$HELPER_APK" | cut -f1))"

curl -sS -f \
  -H "X-Admin-Token: ${TOKEN}" \
  -F "version_name=${VERSION}" \
  -F "app_version_code=${APP_CODE}" \
  -F "helper_version_code=${HELPER_CODE}" \
  -F "changelog=${CHANGELOG}" \
  -F "activate=${ACTIVATE}" \
  -F "assistapp=@${APP_APK}" \
  -F "modehelper=@${HELPER_APK}" \
  "${URL%/}/api/v1/admin/releases"
echo
echo "OK: релиз v${VERSION} опубликован!"
