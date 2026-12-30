"""How often coins in each tenth of one input lagged the middle coin, January 2024 to November 2026. Written into rules2.json as evidence for reasons."""
import json, sys, numpy as np, pandas as pd, engine as e, model as m
flows = pd.concat([pd.read_parquet(p) for p in sorted((e.DATA / "flows").glob("*.parquet"))])
d = e.load(); f, (price, _) = m.features(d, flows), m.outcome(d)
mid = f["size"].index; w = mid + pd.Timedelta(hours=4) >= m.FIRST_TEST
price = price.reindex(mid).where(f["size"].notna())[w]
lag = price.lt(price.median(axis=1), axis=0).where(price.notna()).astype(float)
out = {}
for k in f:
    if k in m.BOOK + ["funding_3d", "market_7d", "market_vol"]: continue
    tenth = np.ceil((f[k][w].rank(axis=1, pct=True)) * 10)
    out[k] = [round(100 * float(lag.where(tenth == t).mean(axis=1).mean()), 1) for t in range(1, 11)]
    print(k, out[k])
rules = json.load(open(sys.argv[1])); rules["lagged_by_tenth"] = out
json.dump(rules, open(sys.argv[1], "w"), indent=1)
