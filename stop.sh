#!/usr/bin/env bash
# Stops the DownStocks server started by run.sh.
cd "$(dirname "$0")"
if [[ -f data/server.pid ]] && kill -0 "$(cat data/server.pid)" 2>/dev/null; then
  kill "$(cat data/server.pid)" && echo "Stopped DownStocks (pid $(cat data/server.pid))"
  rm -f data/server.pid
else
  echo "DownStocks is not running"
fi
