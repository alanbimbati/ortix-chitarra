#!/bin/sh
# Crea .venv con tutto il necessario. Uso: ./install.sh
set -e
cd "$(dirname "$(readlink -f "$0")")"
python3 -m venv .venv
.venv/bin/pip install -q --upgrade pip
.venv/bin/pip install -q torch torchaudio --index-url https://download.pytorch.org/whl/cpu
.venv/bin/pip install -q -r requirements.txt
.venv/bin/pip install -q --no-deps basic-pitch==0.4.0
echo "Pronto: ./chitarratab.sh canzone.mp3"
