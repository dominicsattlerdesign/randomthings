#!/usr/bin/env python3
"""Prüft Feed-Kandidaten mit echten Abrufen: erreichbar, aktuell, Bilder, Paywall-Kennzeichen.

Aufruf: python3 feedcheck.py kandidaten.tsv ergebnis.json
TSV-Spalten: Sparte, Name, Sprache, Ausrichtung, URL
"""
import concurrent.futures as cf
import datetime as dt
import email.utils
import json
import re
import sys
import urllib.request
import xml.etree.ElementTree as ET

UA = "Mozilla/5.0 (compatible; MorgenNews-Feedcheck/1.0)"
PAYWALL = re.compile(r"\b(F\+|WELTplus|Plus-Artikel|Premium|Abo|Paid|Subscribers? only)\b|/plus[/\-0-9]", re.I)
IMG = re.compile(r"<img[^>]+src=[\"']([^\"']+)", re.I)


def local(tag):
    return tag.rsplit("}", 1)[-1].lower() if isinstance(tag, str) else ""


def parse_date(text):
    if not text:
        return None
    text = text.strip()
    try:
        d = email.utils.parsedate_to_datetime(text)
    except (TypeError, ValueError):
        try:
            d = dt.datetime.fromisoformat(text.replace("Z", "+00:00"))
        except ValueError:
            return None
    return d if d.tzinfo else d.replace(tzinfo=dt.timezone.utc)


def dedupe_root_attributes(data):
    """Manche WordPress-Feeds geben denselben Namensraum im Kopf doppelt an."""
    head = re.search(rb"<(rss|feed)\b[^>]*>", data)
    if not head:
        return data
    seen, out = set(), head[0]
    for m in re.finditer(rb"\s([\w:]+)=(\"[^\"]*\"|'[^']*')", head[0]):
        if m[1] in seen:
            out = b"".join(out.rsplit(m[0], 1))
        seen.add(m[1])
    return data.replace(head[0], out, 1)


def parse(data):
    root = ET.fromstring(dedupe_root_attributes(data.lstrip()))
    items = []
    for node in root.iter():
        if local(node.tag) not in ("item", "entry"):
            continue
        it = {"title": "", "link": "", "text": "", "date": None, "image": None}
        for c in node.iter():
            n, t = local(c.tag), (c.text or "").strip()
            media = "search.yahoo.com/mrss" in str(c.tag)
            if n == "title" and not it["title"]:
                it["title"] = t
            elif n == "link" and not it["link"]:
                if c.get("rel", "alternate") == "alternate":
                    it["link"] = t or c.get("href", "")
            elif n in ("pubdate", "published", "date", "updated") and not it["date"]:
                it["date"] = parse_date(t)
            elif n == "thumbnail" and c.get("url"):
                it["image"] = it["image"] or c.get("url")
            elif (media and n == "content" or n == "enclosure") and c.get("url"):
                kind = c.get("type") or c.get("medium") or ""
                if "image" in kind or re.search(r"\.(jpe?g|png|webp)", c.get("url"), re.I):
                    it["image"] = it["image"] or c.get("url")
            elif n in ("description", "summary", "encoded", "content"):
                it["text"] = it["text"] or re.sub(r"<[^>]+>", " ", t).strip()
                m = IMG.search(t)
                if m:
                    it["image"] = it["image"] or m.group(1)
        items.append(it)
    return items


def check(row):
    section, name, lang, lean, url = row
    out = dict(section=section, name=name, lang=lang, lean=lean, url=url, ok=False)
    try:
        req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/rss+xml, application/atom+xml, application/xml, text/xml, */*"})
        with urllib.request.urlopen(req, timeout=15) as r:
            data = r.read(8_000_000)
            out.update(status=r.status, final_url=r.geturl(),
                       etag=bool(r.headers.get("ETag") or r.headers.get("Last-Modified")))
        items = parse(data)
    except Exception as e:  # jeder Fehler gehört ins Ergebnis, nicht in einen Abbruch
        out["error"] = f"{type(e).__name__}: {e}"[:160]
        return out
    now = dt.datetime.now(dt.timezone.utc)
    dates = [i["date"] for i in items if i["date"]]
    age = lambda d: (now - d).total_seconds() / 3600
    out.update(
        ok=bool(items), items=len(items),
        newest_h=round(min(map(age, dates)), 1) if dates else None,
        last24h=sum(age(d) <= 24 for d in dates), last14d=sum(age(d) <= 336 for d in dates),
        images=sum(bool(i["image"]) for i in items), teasers=sum(bool(i["text"]) for i in items),
        paywall=sum(bool(PAYWALL.search(i["title"] + " " + i["link"])) for i in items),
        entries=[{**i, "date": i["date"].isoformat() if i["date"] else None, "text": i["text"][:400]} for i in items],
    )
    return out


def main():
    src, dst = sys.argv[1:3]
    rows = [l.rstrip("\n").split("\t") for l in open(src, encoding="utf-8") if l.strip() and not l.startswith("#")]
    with cf.ThreadPoolExecutor(16) as ex:
        results = list(ex.map(check, rows))
    json.dump(results, open(dst, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    for r in results:
        if r["ok"]:
            print(f"OK    {r['section']:<12}{r['name']:<32}n={r['items']:<4}neu={r['newest_h']}h 24h={r['last24h']} 14d={r['last14d']} bild={r['images']} text={r['teasers']} plus={r['paywall']}")
        else:
            print(f"FEHLER {r['section']:<12}{r['name']:<32}{r.get('error', 'keine Einträge')}")


if __name__ == "__main__":
    main()
