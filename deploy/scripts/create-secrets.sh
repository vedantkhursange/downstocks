#!/usr/bin/env bash
# Creates the downstocks-secrets Secret in a namespace. Run it ON the k3s node, typing values at the
# keyboard, so passwords never pass through git, chat or a laptop file.
#   ./create-secrets.sh downstocks-dev
set -euo pipefail
NS="${1:?namespace, e.g. downstocks-dev}"
KUBECTL="${KUBECTL:-sudo kubectl}"
rand() { head -c 48 /dev/urandom | base64 | tr -d '/+=\n' | cut -c1-40; }

echo "Creating secrets in namespace $NS. Press Enter to accept a [default]."
read -r -p "Admin email(s), comma separated: " ADMIN_EMAILS
read -r -p "Invite code for sign-up (empty = open sign-up): " INVITE
read -r -p "SMTP host for login codes [smtp.gmail.com]: " MAIL_HOST; MAIL_HOST="${MAIL_HOST:-smtp.gmail.com}"
read -r -p "SMTP port [587]: " MAIL_PORT; MAIL_PORT="${MAIL_PORT:-587}"
read -r -p "SMTP username (e.g. the sending Gmail address): " MAIL_USER
read -r -s -p "SMTP password / app password (hidden): " MAIL_PASS; echo
read -r -p "From address [DownStocks <$MAIL_USER>]: " MAIL_FROM; MAIL_FROM="${MAIL_FROM:-DownStocks <$MAIL_USER>}"

$KUBECTL get ns "$NS" >/dev/null 2>&1 || $KUBECTL create ns "$NS"
EXISTING_DB_PW="$($KUBECTL -n "$NS" get secret downstocks-secrets -o jsonpath='{.data.SPRING_DATASOURCE_PASSWORD}' 2>/dev/null | base64 -d || true)"
DB_PW="${EXISTING_DB_PW:-$(rand)}"   # keep the DB password if the secret already exists
EXISTING_AUTH="$($KUBECTL -n "$NS" get secret downstocks-secrets -o jsonpath='{.data.DOWNSTOCKS_AUTH_SECRET}' 2>/dev/null | base64 -d || true)"
AUTH="${EXISTING_AUTH:-$(rand)$(rand)}"

$KUBECTL -n "$NS" create secret generic downstocks-secrets \
  --from-literal=SPRING_DATASOURCE_PASSWORD="$DB_PW" \
  --from-literal=DOWNSTOCKS_AUTH_SECRET="$AUTH" \
  --from-literal=DOWNSTOCKS_ADMIN_EMAILS="$ADMIN_EMAILS" \
  --from-literal=DOWNSTOCKS_INVITE_CODE="$INVITE" \
  --from-literal=SPRING_MAIL_HOST="$MAIL_HOST" \
  --from-literal=SPRING_MAIL_PORT="$MAIL_PORT" \
  --from-literal=SPRING_MAIL_USERNAME="$MAIL_USER" \
  --from-literal=SPRING_MAIL_PASSWORD="$MAIL_PASS" \
  --from-literal=DOWNSTOCKS_MAIL_FROM="$MAIL_FROM" \
  --dry-run=client -o yaml | $KUBECTL apply -f -
echo "Done. Restart the app to pick up changes: $KUBECTL -n $NS rollout restart deployment downstocks"
