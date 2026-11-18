#!/usr/bin/env bash
# Starts DownStocks in the background on http://localhost:8090.
#   ./run.sh           start (builds first if there is no jar yet)
#   ./run.sh --build   rebuild the web app and the server, then start
# Logs go to data/server.log; stop with ./stop.sh.
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$(pwd)"
JAR="$ROOT/backend/target/downstocks-0.1.0.jar"
PORT="${DOWNSTOCKS_PORT:-8090}"
mkdir -p "$ROOT/data"

if [[ "${1:-}" == "--build" || ! -f "$JAR" ]]; then
  echo "Building the web app…"
  (cd frontend && npm install --no-audit --no-fund >/dev/null && npx vite build >/dev/null)
  echo "Building the server…"
  (cd backend && mvn -q -DskipTests package)
fi

if [[ -f data/server.pid ]] && kill -0 "$(cat data/server.pid)" 2>/dev/null; then
  echo "DownStocks is already running (pid $(cat data/server.pid)) on http://localhost:$PORT"
  exit 0
fi

cd backend
DOWNSTOCKS_DATA="$ROOT/data" nohup java -jar "$JAR" --server.port="$PORT" >>"$ROOT/data/server.log" 2>&1 &
echo $! >"$ROOT/data/server.pid"
cd "$ROOT"

for _ in $(seq 1 60); do
  if curl -fs "http://localhost:$PORT/api/health" >/dev/null 2>&1; then
    echo "DownStocks is running on http://localhost:$PORT (pid $(cat data/server.pid))"
    exit 0
  fi
  sleep 1
done
echo "DownStocks did not start in time; see data/server.log" >&2
exit 1
