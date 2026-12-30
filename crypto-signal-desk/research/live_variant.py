"""After the planned test: can the winner run live without funding, which Binance only publishes monthly? Also calibrates lag odds."""
import json, numpy as np, pandas as pd, engine as e, model as m
flows = pd.concat([pd.read_parquet(p) for p in sorted((e.DATA / "flows").glob("*.parquet"))])
d = e.load(); f, (price, paid) = m.features(d, flows), m.outcome(d)
mid = f["size"].index; price, paid = price.reindex(mid).where(f["size"].notna()), paid.reindex(mid)
x = pd.concat({k: v.stack(future_stack=True) for k, v in f.items()}, axis=1)
x = x[x["size"].notna() & (x.index.get_level_values(0) >= "2023-01-01")]
days = pd.Series(x.index.get_level_values(0), index=x.index)
y = (price.rank(axis=1, pct=True) - .5).stack(future_stack=True).reindex(x.index)
base = [k for k in f if k not in m.FLOW + m.BOOK]
sets = {"M1": base, "M1_no_funding": [k for k in base if k != "funding_3d"], "M2_no_funding": [k for k in base if k != "funding_3d"] + m.FLOW}
w = mid + pd.Timedelta(hours=4) >= m.FIRST_TEST; ics = {}; rng = np.random.default_rng(0)
def go(name, cols, target):
    p, _ = m.walk(x, target, days, cols); r = p.unstack().reindex(index=mid, columns=price.columns)
    ic, lag, gross, net = (s[w] for s in m.score(r, price, paid)); ics[name] = ic
    both = r.where(price.notna()); fifth = np.ceil(both.rank(axis=1, pct=True) * 5); pr = price.where(both.notna())
    late = pr.lt(pr.median(axis=1), axis=0).where(pr.notna()).astype(float); cut = pd.Timestamp("2026-01-01", tz="UTC")
    share = lambda q: [round(100 * float(late[q].where(fifth[q] == k).mean(axis=1).mean()), 1) for k in range(1, 6)]
    top = pr.where(fifth == 5).mean(axis=1)[w]; allc = pr.mean(axis=1)[w]
    print(name, "ic", round(ic.mean(), 4), "t", round(e.summary(ic)["t"], 1), "lag by fifth 2024-25", share(w & (mid < cut)), "2026", share(mid >= cut),
          "| top fifth mean %", round(100 * top.mean(), 3), "all coins", round(100 * allc.mean(), 3), "top excess t", round(e.summary(top - allc)["t"], 2), "| net LS", round(100 * net.mean(), 3), flush=True)
for k, c in sets.items(): go(k, c, y)
go("shuffled_within_day", base, y.groupby(level=0).transform(lambda s: rng.permutation(s.to_numpy())))
for k in ("M1_no_funding", "M2_no_funding"): print(k, "minus M1 t", e.summary((ics[k] - ics["M1"]).dropna())["t"])
