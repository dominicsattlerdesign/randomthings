#!/usr/bin/env python3
"""Stichprobe: öffnet je Quelle 3 Artikel und sucht Hinweise auf eine Bezahlschranke.

Aufruf: python3 paywall.py ergebnis.json   (Ausgabe von feedcheck.py)
"""
import concurrent.futures as cf
import json
import re
import sys
import urllib.request

from feedcheck import UA

LOCK = re.compile(r'"isAccessibleForFree"\s*:\s*"?false', re.I)
FREE = re.compile(r'"isAccessibleForFree"\s*:\s*"?true', re.I)


def probe(job):
    name, link = job
    try:
        req = urllib.request.Request(link, headers={"User-Agent": UA})
        with urllib.request.urlopen(req, timeout=12) as r:
            page = r.read(4_000_000).decode("utf-8", "replace")
    except Exception as e:
        return name, "?" + str(e)[-60:], 0
    words = sum(len(re.sub(r"<[^>]+>", " ", p).split()) for p in re.findall(r"<p\b.*?</p>", page, re.S | re.I))
    return name, "BEZAHL" if LOCK.search(page) else "frei" if FREE.search(page) else "ohne Angabe", words


if __name__ == "__main__":
    data = [r for r in json.load(open(sys.argv[1], encoding="utf-8")) if r["ok"]]
    jobs = [(r["name"], e["link"]) for r in data for e in r["entries"][:3]]
    out = {}
    with cf.ThreadPoolExecutor(24) as ex:
        for name, state, words in ex.map(probe, jobs):
            out.setdefault(name, []).append(f"{state}/{words}W")
    for name, v in out.items():
        print(f"{name:<28}", " | ".join(v))
