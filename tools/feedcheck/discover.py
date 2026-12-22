#!/usr/bin/env python3
"""Findet zu einer Website den Feed: erst <link rel=alternate>, dann übliche Pfade.

Aufruf: python3 discover.py https://seite-a.de https://seite-b.de ...
"""
import concurrent.futures as cf
import html
import re
import sys
import urllib.parse
import urllib.request

from feedcheck import UA, check

PATHS = ["/feed", "/feed/", "/rss", "/rss.xml", "/feed.xml", "/atom.xml", "/index.xml"]


def feed_links(base, page):
    for tag in re.findall(r"<(?:link|a)\b[^>]*>", page, re.I):
        href = re.search(r"href=[\"']?([^\"' >]+)", tag, re.I)
        if href and (re.search(r"application/(rss|atom)\+xml", tag, re.I) or re.search(r"rss|/feed", href[1], re.I)):
            yield urllib.parse.urljoin(base, html.unescape(href[1]))


def discover(site):
    urls = []
    try:
        req = urllib.request.Request(site, headers={"User-Agent": UA})
        with urllib.request.urlopen(req, timeout=12) as r:
            urls = list(feed_links(r.geturl(), r.read(3_000_000).decode("utf-8", "replace")))
        note = ""
    except Exception as e:
        note = str(e)[:90]
    host = urllib.parse.urlsplit(site).netloc
    urls = [u for u in urls if "comment" not in u and urllib.parse.urlsplit(u).netloc.endswith(host.removeprefix("www."))][:8]
    urls += [urllib.parse.urljoin(site, p) for p in PATHS]
    found = []
    for u in dict.fromkeys(urls):
        r = check(("-", site, "-", "-", u))
        if r["ok"]:
            found.append(r)
            if len(found) == 3:
                break
        note = note or r.get("error", "")[:90]
    return site, found, note


if __name__ == "__main__":
    with cf.ThreadPoolExecutor(20) as ex:
        for site, found, note in ex.map(discover, sys.argv[1:]):
            print("##", site, "" if found else "KEIN FEED " + note)
            for r in found:
                print(f"   {r['final_url']} n={r['items']} neu={r['newest_h']}h 24h={r['last24h']} 14d={r['last14d']} bild={r['images']} plus={r['paywall']} | " + " / ".join(e["title"][:60] for e in r["entries"][:2]))
