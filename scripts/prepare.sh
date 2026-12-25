#!/bin/bash
set -euo pipefail

if ! id -u chatproject >/dev/null 2>&1; then
    useradd --system --user-group --no-create-home --shell /sbin/nologin chatproject
fi

chown root:chatproject /opt/chatproject
chmod 0750 /opt/chatproject

chown root:chatproject /opt/chatproject/chatproject.jar /opt/chatproject/start.py
chmod 0640 /opt/chatproject/chatproject.jar /opt/chatproject/start.py

chown root:root /etc/systemd/system/chatproject.service
chmod 0644 /etc/systemd/system/chatproject.service
