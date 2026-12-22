#!/usr/bin/env python3
"""Schreibt core/src/main/resources/sprache/modelle.tsv neu.

Aufruf: python3 tools/translation/modelle.py en-de es-en
Lädt Mozillas veröffentlichte Modelle einmal herunter und notiert Adresse, Größen und Prüfsumme.
"""
import gzip
import hashlib
import json
import pathlib
import sys
import urllib.request

INDEX = "https://storage.googleapis.com/moz-fx-translations-data--303e-prod-translations-data/db/models.json"
OUT = pathlib.Path(__file__).parents[2] / "core/src/main/resources/sprache/modelle.tsv"
NAMES = {"model": "model", "lexicalShortlist": "shortlist", "vocab": "vocab"}


def get(url):
    with urllib.request.urlopen(url, timeout=120) as response:
        return response.read()


index = json.loads(get(INDEX))
rows = ["# Sprachpakete von Mozilla: Paar, Datei, Adresse, Größe des Downloads, Größe entpackt, SHA-256 entpackt. Erzeugt von tools/translation/modelle.py"]
for pair in sys.argv[1:]:
    release = next(m for m in index["models"][pair] if m["releaseStatus"] == "Release")
    if set(release["files"]) != set(NAMES):
        sys.exit(f"{pair}: unerwartete Dateien {list(release['files'])}")
    for key, name in NAMES.items():
        url = index["baseUrl"].rstrip("/") + "/" + release["files"][key]["path"]
        packed = get(url)
        data = gzip.decompress(packed)
        rows.append("\t".join([pair, name, url, str(len(packed)), str(len(data)), hashlib.sha256(data).hexdigest()]))
OUT.write_text("\n".join(rows) + "\n")
