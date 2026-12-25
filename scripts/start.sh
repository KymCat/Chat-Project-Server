#!/bin/bash
set -euo pipefail

systemctl daemon-reload
systemctl enable chatproject.service
systemctl restart chatproject.service
