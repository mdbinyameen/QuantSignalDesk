"""Train the live second engine once on all outcomes through November 2026, save engine2.txt, and check that live inputs equal the study's."""
import json, numpy as np, pandas as pd, engine as e, model as m
flows = pd.concat([pd.read_parquet(p) for p in sorted((e.DATA / "flows").glob("*.parquet"))])
d = e.load(); f, (price, paid) = m.features(d, flows), m.outcome(d)
mid = f["size"].index; price, paid = price.reindex(mid).where(f["size"].notna()), paid.reindex(mid)
cols = [k for k in f if k not in m.BOOK + ["funding_3d"]]
x = pd.concat({k: v.stack(future_stack=True) for k, v in f.items()}, axis=1)
x = x[x["size"].notna() & (x.index.get_level_values(0) >= "2023-01-01")]
days = pd.Series(x.index.get_level_values(0), index=x.index)
y = (price.rank(axis=1, pct=True) - .5).stack(future_stack=True).reindex(x.index)
p, _ = m.walk(x, y, days, cols); r = p.unstack().reindex(index=mid, columns=price.columns)
w = mid + pd.Timedelta(hours=4) >= m.FIRST_TEST
ic, lag, *_ = (s[w] for s in m.score(r, price, paid)); s = e.summary(lag - .5)
print("tested", json.dumps({"from": "2024-01", "to": "2026-11", "days": int(lag.notna().sum()), "flagged_lagged_pct": round(100 * float(lag.mean()), 1), "t": round(s["t"], 1)}))
ok = y.notna(); g = m.lgb.LGBMRegressor(**m.SETTINGS).fit(x.loc[ok, cols], y[ok]); g.booster_.save_model("engine2.txt")
print("rows", int(ok.sum()), "last", days[ok].max(), cols)
# The live job sees 100 days of candles and one day of positioning. Its features must equal the study's.
cut = {k: v.iloc[-600:] for k, v in d.items()}; cut = {k: v.loc[:, cut["close"].notna().any()] for k, v in cut.items()}
one = flows[pd.to_datetime(flows.day) == mid[-1].tz_localize(None).normalize()]
live = m.features(cut, one)
for k in cols:
    a, b = f[k].iloc[-1].dropna(), live[k].iloc[-1].dropna()
    print(k, len(a), len(b), "max gap", float((a - b).abs().max()))
