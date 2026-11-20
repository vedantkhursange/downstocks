#!/usr/bin/env bash
# Adds the Firebase web settings (for "Continue with Google" and mobile OTP) to downstocks-secrets.
# Run it ON the k3s node and paste the two values from Firebase console > Project settings > Your apps.
#   ./set-firebase.sh downstocks-dev
set -euo pipefail
NS="${1:?namespace, e.g. downstocks-dev}"
KUBECTL="${KUBECTL:-sudo kubectl}"
PROJECT="${FIREBASE_PROJECT:-downstocks-3a2af}"

echo "Firebase project: $PROJECT"
read -r -p "Paste apiKey (the text inside the quotes after apiKey:): " API_KEY
read -r -p "Paste appId (looks like 1:123456789:web:abc...): " APP_ID
API_KEY="$(echo "$API_KEY" | tr -d ' \",')"
APP_ID="$(echo "$APP_ID" | tr -d ' \",')"
[[ "$API_KEY" == AIza* ]] || { echo "That apiKey doesn't look right (it starts with AIza). Nothing changed."; exit 1; }
[[ "$APP_ID" == *:web:* ]] || { echo "That appId doesn't look right (it contains :web:). Nothing changed."; exit 1; }

b64() { printf '%s' "$1" | base64 | tr -d '\n'; }
$KUBECTL -n "$NS" patch secret downstocks-secrets --type merge -p "{\"data\":{
  \"DOWNSTOCKS_FIREBASE_PROJECT_ID\":\"$(b64 "$PROJECT")\",
  \"DOWNSTOCKS_FIREBASE_AUTH_DOMAIN\":\"$(b64 "$PROJECT.firebaseapp.com")\",
  \"DOWNSTOCKS_FIREBASE_API_KEY\":\"$(b64 "$API_KEY")\",
  \"DOWNSTOCKS_FIREBASE_APP_ID\":\"$(b64 "$APP_ID")\"}}"
$KUBECTL -n "$NS" rollout restart deployment downstocks
echo "Done. The site restarts in about a minute with Google and mobile sign-in switched on."
