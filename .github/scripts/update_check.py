import json, re, sys

def seed(folder, out):
    """2.4.6's plain syncs and its multi syncs, each written by it, in one store."""
    a = json.load(open(folder + "/store-2.4.6.json")); b = json.load(open(folder + "/multi-2.4.6.json"))["store"]
    for k, v in b.items():
        if k == "settings": continue
        if isinstance(v, list): a[k] = (a.get(k) or []) + [x for x in v if x not in (a.get(k) or [])]
        elif isinstance(v, dict): a[k] = {**v, **(a.get(k) or {})}
    a["settings"]["appLock"] = False  # The lock page hid the lists in the first check.
    json.dump(a, open(out, "w"))
    print("CHECK seed: %d syncs, %d multi syncs, %d runs in the history" % (len(a["jobs"]), len(a.get("groups") or []), len(a["reports"])))

def texts(path):
    s = open(path, encoding="utf-8", errors="replace").read()
    seen = []
    for t in re.findall(r'(?:text|content-desc)="([^"]+)"', s):
        if t not in seen: seen.append(t)
    print(" | ".join(seen)[:1500])

def compare(p, q):
    a, b = json.load(open(p)), json.load(open(q)); bad = 0
    def ids(d, k): return {x["id"]: x for x in d.get(k) or []}
    for k, name in (("jobs", "syncs"), ("groups", "multi syncs"), ("reports", "history")):
        x, y = ids(a, k), ids(b, k); lost, new = sorted(set(x) - set(y)), sorted(set(y) - set(x))
        diff = {}
        for i in set(x) & set(y):
            for f in x[i]:
                if x[i][f] != y[i].get(f, "(gone)"): diff.setdefault(f, []).append((x[i].get("name", i), x[i][f], y[i].get(f, "(gone)")))
        print("CHECK %s: %d before, %d after, lost %s, new %s, fields changed: %s" % (name, len(x), len(y), lost, new, {f: (len(v), str(v[0])[:220]) for f, v in diff.items()} or "none"))
        bad |= bool(lost) or (k != "reports" and bool(new))
    for k in ("matchCache", "autoMatches", "ignoredTracks", "pairStates", "missCache"):
        x, y = a.get(k) or {}, b.get(k) or {}
        same = sum(1 for i in x if i in y and y[i] == x[i]) if isinstance(x, dict) else sum(1 for i in x if i in y)
        print("CHECK %s: %d before, %d after, %d the same" % (k, len(x), len(y), same)); bad |= len(y) < len(x)
        if isinstance(x, dict) and same < len(x):
            old = sum(1 for i in x if i in y and isinstance(x[i], dict) and all(y[i].get(f) == v for f, v in x[i].items()))
            new = sorted({f + ("" if not y[i][f] else " (not empty)") for i in x if i in y and isinstance(y[i], dict) for f in y[i] if f not in x[i]})
            print("CHECK %s: every old field the same in %d of %d; new fields: %s" % (k, old, len(x), new)); bad |= old < len(x)
    s, t = a["settings"], b["settings"]
    print("CHECK settings changed: %s" % ({f: (str(s[f])[:80], str(t.get(f, "(gone)"))[:80]) for f in s if s[f] != t.get(f, "(gone)")} or "none"))
    return bad

sys.exit({"seed": seed, "texts": texts, "compare": compare}[sys.argv[1]](*sys.argv[2:]))
