"""Lernt das kleine Wortmodell für „Only Good News“.

Vorher `./gradlew :core:test --tests '*GoodNewsFilterTest*'` laufen lassen: Das schreibt core/build/merkmale.tsv.
Braucht numpy und scikit-learn. Mit `--schreiben` wird core/src/main/resources/goodnews/modell.tsv ersetzt.
"""
import collections, pathlib, sys, warnings
import numpy as np
from sklearn.feature_extraction import DictVectorizer
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import StratifiedKFold

warnings.filterwarnings("ignore")
ROOT = pathlib.Path(__file__).resolve().parents[2] / "core"
rows = [l.rstrip("\n").split("\t") for l in open(ROOT / "build/merkmale.tsv", encoding="utf-8")]
rows = [r for r in rows if not r[3]]  # nur, was die Ausschlussregeln übrig lassen
label = np.array([r[1] for r in rows]); y = (label == "gut").astype(int)
part = np.array([r[0] for r in rows]); tier = np.array([r[2] for r in rows])
feats = [r[5].split("|") for r in rows]
count = collections.Counter(f for fs in feats for f in fs)
KEEP = {f for f, n in count.items() if n >= 2}


def matrix(items, vec=None):
    dicts = [{f: 1 / np.sqrt(len(fs)) for f in fs if f in KEEP} for fs in items]
    if vec is None:
        vec = DictVectorizer(); return vec.fit_transform(dicts), vec
    return vec.transform(dicts), vec


def fit(idx, c):
    x, vec = matrix([feats[i] for i in idx])
    weight = np.where(label[idx] == "grenzfall", 0.5, 1.0)
    return LogisticRegression(C=c, class_weight="balanced", max_iter=5000).fit(x, y[idx], sample_weight=weight), vec


def report(name, score, idx):
    order = idx[np.argsort(-score[idx])]
    print(name, "  ".join(f"{k}: " + "/".join(str((label[order[:k]] == l).sum()) for l in ("gut", "grenzfall", "nicht")) for k in (20, 30, 40, 60, 80, 100) if k <= len(idx)))


for c in (3, 10, 30):
    old, new = np.where(part != "pruefung5")[0], np.where(part == "pruefung5")[0]
    m, vec = fit(old, c); s = np.zeros(len(rows)); s[new] = m.decision_function(matrix([feats[i] for i in new], vec)[0]); report(f"C={c} neu nach alt", s, new)
    s = np.zeros(len(rows))
    for seed in range(4):
        for tr, te in StratifiedKFold(8, shuffle=True, random_state=seed).split(feats, y):
            m, vec = fit(tr, c); s[te] += m.decision_function(matrix([feats[i] for i in te], vec)[0]) / 4
    report(f"C={c} Kreuzprobe  ", s, np.arange(len(rows)))
    if c == 10: cross = s.copy()

for t in ("GOOD_NEWS_MEDIUM", "GEMISCHT"):
    idx = np.where(tier == t)[0]; order = idx[np.argsort(-cross[idx])]
    print(t, len(idx), [(round(float(cross[i]), 2), label[i][:3], rows[i][4][:60]) for i in order if label[i] == "nicht"][:12])
    for th in (0, .3, .6, .9, 1.2, 1.5):
        sel = idx[cross[idx] >= th]; print("  ab", th, collections.Counter(label[sel]))

if "--schreiben" in sys.argv:
    medium, mixed = sys.argv[-2:]
    m, vec = fit(np.arange(len(rows)), 10)
    with open(ROOT / "src/main/resources/goodnews/modell.tsv", "w", encoding="utf-8") as out:
        out.write("# Erzeugt von tools/goodnews/lernen.py. Merkmal, Gewicht.\n")
        out.write(f"&bias\t{m.intercept_[0]:.3f}\n&medium\t{medium}\n&gemischt\t{mixed}\n")
        for f, w in sorted(zip(vec.get_feature_names_out(), m.coef_[0])):
            if abs(w) >= 0.03: out.write(f"{f}\t{w:.3f}\n")
