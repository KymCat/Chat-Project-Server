#!/bin/bash
set -euo pipefail

health_url=http://127.0.0.1:8080/actuator/health
max_attempts=20

for ((attempt = 1; attempt <= max_attempts; attempt++)); do
    if response=$(curl --fail --silent --max-time 3 "$health_url") &&
        /usr/bin/python3 -c 'import json, sys; sys.exit(json.load(sys.stdin).get("status") != "UP")' <<< "$response"; then
        echo "ChatProject health check passed."
        exit 0
    fi

    if ((attempt < max_attempts)); then
        sleep 2
    fi
done

echo "ChatProject did not report UP at $health_url." >&2
exit 1
