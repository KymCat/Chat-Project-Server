#!/bin/bash
set -euo pipefail

load_state=$(systemctl show --property=LoadState --value chatproject.service)
if [[ "$load_state" != "not-found" ]]; then
    systemctl stop chatproject.service
fi
