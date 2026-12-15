#!/bin/sh
# Avvio: chitarratab.sh canzone.mp3 [opzioni]
DIR="$(dirname "$(readlink -f "$0")")"
PYTHONPATH="$DIR${PYTHONPATH:+:$PYTHONPATH}" exec "$DIR/.venv/bin/python" -W ignore -m chitarratab "$@"
