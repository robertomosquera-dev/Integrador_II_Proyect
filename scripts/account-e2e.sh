#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
java_bin="$(command -v java)"
if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/java" ]]; then
  java_bin="$JAVA_HOME/bin/java"
  export PATH="$JAVA_HOME/bin:$PATH"
fi
# Only this explicitly requested mode reads Notification's private local configuration.
if [[ "${1:-}" == "resend" ]]; then
  if [[ "${NOTIFICATION_ALLOW_REAL_EMAIL:-}" != "1" ]]; then
    echo "Define NOTIFICATION_ALLOW_REAL_EMAIL=1 para autorizar un solo correo técnico." >&2
    exit 2
  fi
  if [[ -f "$ROOT/notification/.env.local" ]]; then
    set -a
    if ! source "$ROOT/notification/.env.local" >/dev/null 2>&1; then
      echo "No se pudo cargar notification/.env.local; revisa su formato sin publicar su contenido." >&2
      exit 2
    fi
    set +a
  fi
  for required in RESEND_API_KEY RESEND_FROM_EMAIL NOTIFICATION_TEST_RECIPIENT; do
    if [[ -z "${!required:-}" ]]; then
      echo "Falta $required en notification/.env.local o en el entorno de este comando." >&2
      exit 2
    fi
  done
  # This mode always targets Resend; local HTTP overrides belong to simulated tests only.
  unset RESEND_URL
  exec "$ROOT/notification/mvnw" -f "$ROOT/notification/pom.xml" -Dtest=RealResendAcceptanceIT test
fi
if ! "$java_bin" -version 2>&1 | grep -Eq 'version "25([.]|"|-)'; then
  echo "Gateway requiere el JDK 25 definido por gateway/pom.xml. Configura JAVA_HOME antes de ejecutar este script." >&2
  exit 2
fi
if [[ "${1:-}" == "compose" ]]; then
  exec "$ROOT/account/mvnw" -f "$ROOT/account/pom.xml" -Dtest=AccountUserSystem#composePlatform test
fi
if [[ "${1:-}" == "admin" ]]; then
  for project in account gateway; do
    "$ROOT/$project/mvnw" -f "$ROOT/$project/pom.xml" -DskipTests package
  done
  exec "$ROOT/account/mvnw" -f "$ROOT/account/pom.xml" -Dtest=AccountUserSystem#adminWeb test
fi
if [[ "${1:-}" == "transaction" ]]; then
  for project in account gateway Transaction; do
    "$ROOT/$project/mvnw" -f "$ROOT/$project/pom.xml" -DskipTests package
  done
  exec "$ROOT/account/mvnw" -f "$ROOT/account/pom.xml" -Dtest=AccountUserSystem#transactionTransfer test
fi
: "${ACCOUNT_E2E_FACE:?Define la ruta externa a la foto biométrica autorizada}"
: "${ACCOUNT_E2E_LIVE_VIDEO:?Define la ruta externa al video de prueba de vida autorizado}"
private_tmp="$(mktemp -d "${TMPDIR:-/tmp}/account-e2e-private.XXXXXX")"
chmod 700 "$private_tmp"
trap 'rm -rf "$private_tmp"' EXIT
if [[ -z "${ACCOUNT_E2E_FACE_THIRD:-}" ]]; then
  ACCOUNT_E2E_FACE_THIRD="$private_tmp/face-second-frame.jpg" \
    "$ROOT/user_service/.venv/bin/python" -B - <<'PY'
import os
from pathlib import Path
import cv2

video = cv2.VideoCapture(os.environ["ACCOUNT_E2E_LIVE_VIDEO"])
if not video.isOpened():
    raise SystemExit("No se pudo decodificar el video autorizado para la captura secundaria")
count = int(video.get(cv2.CAP_PROP_FRAME_COUNT))
video.set(cv2.CAP_PROP_POS_FRAMES, count // 2)
read, frame = video.read()
video.release()
if not read or not cv2.imwrite(os.environ["ACCOUNT_E2E_FACE_THIRD"], frame, [cv2.IMWRITE_JPEG_QUALITY, 95]):
    raise SystemExit("No se pudo generar la captura secundaria privada")
PY
  export ACCOUNT_E2E_FACE_THIRD="$private_tmp/face-second-frame.jpg"
fi
"$ROOT/account/mvnw" -f "$ROOT/account/pom.xml" -DskipTests package
"$ROOT/account/mvnw" -f "$ROOT/gateway/pom.xml" -DskipTests package
"$ROOT/Transaction/mvnw" -f "$ROOT/Transaction/pom.xml" -DskipTests package
"$ROOT/notification/mvnw" -f "$ROOT/notification/pom.xml" -DskipTests package
"$ROOT/account/mvnw" -f "$ROOT/account/pom.xml" -Dtest=AccountUserSystem#registration_recovery_and_transfer_over_real_http test
