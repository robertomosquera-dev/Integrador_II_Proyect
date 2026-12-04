#!/usr/bin/env bash
# Start exactly one local process, with the project's existing dotenv/dev profiles.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
service="${1:-}"
case "$service" in
  account|user|notification|relay|transaction|gateway) ;;
  *) echo "Uso: $0 {account|user|notification|relay|transaction|gateway}" >&2; exit 2 ;;
esac
set -a
if ! source "$ROOT/user_service/.env.local" >/dev/null 2>&1; then
  echo 'No se pudo cargar la configuración de desarrollo de User Service.' >&2
  exit 2
fi
set +a
# Resend is never inherited by User, the relay or the financial/Gateway processes.
unset RESEND_API_KEY RESEND_FROM_EMAIL RESEND_URL NOTIFICATION_TEST_RECIPIENT NOTIFICATION_ALLOW_REAL_EMAIL
export LOCAL_PUBLIC_KEY="file:$ROOT/user_service/keys/public.pem"
export SPRING_PROFILES_ACTIVE=dev
export SPRING_DEVTOOLS_LIVERELOAD_ENABLED=false
if [[ "$service" != user ]]; then unset USER_JWT_PRIVATE_KEY_PATH; fi
case "$service" in
  user)
    cd "$ROOT/user_service"
    exec .venv/bin/python -B -m uvicorn main:app --host 127.0.0.1 --port 8000 ;;
  relay)
    cd "$ROOT/user_service"
    exec .venv/bin/python -B -m notifications.relay ;;
  account)
    export DB_ACCOUNT_HOST=localhost DB_ACCOUNT_PORT=5432 DB_ACCOUNT_USERNAME="$DB_USER" DB_ACCOUNT_PASSWORD="$DB_PASSWORD"
    export ACCOUNT_JWT_PUBLIC_KEY="$LOCAL_PUBLIC_KEY" ACCOUNT_JWT_ISSUER="$ISSUER" ACCOUNT_JWT_AUDIENCE="$AUDIENCE"
    export ACCOUNT_PORT=8082 ACCOUNT_OUTBOX_DISPATCH_ENABLED=true
    project=account ;;
  notification)
    set -a
    if ! source "$ROOT/notification/.env.local" >/dev/null 2>&1; then
      echo 'No se pudo cargar la configuración local de Notification.' >&2; exit 2
    fi
    set +a
    unset RESEND_URL NOTIFICATION_ALLOW_REAL_EMAIL
    export DB_NOTIFICATION_HOST=localhost DB_NOTIFICATION_PORT=5432
    project=notification ;;
  transaction)
    export TRANSACTION_DB_URL=jdbc:postgresql://localhost:5432/transaction
    export TRANSACTION_DB_USERNAME="$DB_USER" TRANSACTION_DB_PASSWORD="$DB_PASSWORD"
    export TRANSACTION_JWT_PUBLIC_KEY="$LOCAL_PUBLIC_KEY" TRANSACTION_JWT_ISSUER="$ISSUER" TRANSACTION_JWT_AUDIENCE="$AUDIENCE"
    export ACCOUNT_SERVICE_URL=http://localhost:8082 TRANSACTION_PORT=8083
    project=Transaction ;;
  gateway)
    export USER_SERVICE_URL=http://localhost:8000 ACCOUNT_SERVICE_URL=http://localhost:8082 TRANSACTION_SERVICE_URL=http://localhost:8083 GATEWAY_PORT=8080
    project=gateway ;;
esac
if [[ "$service" == gateway || "$service" == transaction ]]; then
  java_bin="${JAVA_HOME:+$JAVA_HOME/bin/}java"
  if ! "$java_bin" -version 2>&1 | grep -Eq 'version "25([.]|"|-)'; then
    for candidate in "${JAVA25_HOME:-/nonexistent}" "$HOME"/.sdkman/candidates/java/25*; do
      if [[ -x "$candidate/bin/java" ]]; then export JAVA_HOME="$candidate"; break; fi
    done
  fi
fi
if [[ -n "${JAVA_HOME:-}" ]]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
cd "$ROOT/$project"
exec ./mvnw spring-boot:run -Dspring-boot.run.addResources=true
