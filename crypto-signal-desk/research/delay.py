"""Does the frozen 24h score still work when published late? Signal at the 00:00 UTC close, entry at the 16:00 UTC open, 24h hold.

A robustness check of frozen rules. It selects nothing. Probabilities are calibrated before the split and checked after it.
"""
import json
import numpy as np, pandas as pd
import engine as e

d = e.load()
weights = json.loads((e.OUT / "frozen.json").read_text())["rules"]["24h"]
score = e.blend(e.signals(d), weights)
midnight = score.index.hour == 20
out = {}
probability = None
for late in (0, 4):
    enter = d["open"].shift(-1 - late)
    ret = d["close"].ffill().shift(-6 - late) / enter - 1
    ret.iloc[-(7 + late):] = np.nan
    s, r = score[midnight], ret[midnight]
    r = r.where(s.notna())
    lag = (r.lt(r.median(axis=1), axis=0)).where(r.notna()).astype(float)
    fifth = np.ceil(s.rank(axis=1, pct=True) * 5)
    ic = e.ics(s, r)
    before, after = s.index < e.SPLIT - pd.Timedelta(days=2), s.index >= e.SPLIT
    row = {}
    for name, m in (("before", before), ("after", after)):
        share = {int(k): lag[m].where(fifth[m] == k).mean(axis=1) for k in range(1, 6)}
        row[name] = {"ic": e.summary(ic[m]), "lag_pct": [round(100 * float(x.mean()), 1) for x in share.values()],
                     "t_bottom": e.summary(share[1] - .5)["t"], "daily_sd_bottom": round(100 * float(share[1].std()), 1)}
    p = np.array(row["before"]["lag_pct"]) / 100
    f, y = fifth[after].stack(), lag[after].stack()
    both = pd.concat([f, y], axis=1).dropna(); both.columns = ["f", "y"]
    row["brier_after"] = float(((p[both.f.astype(int) - 1] - both.y) ** 2).mean())
    row["brier_coin_flip"] = float(((.5 - both.y) ** 2).mean())
    row["brier_base_rate"] = float(((both.y.mean() - both.y) ** 2).mean())
    row["brier_daily_gain_t"] = e.summary((((.5 - both.y) ** 2) - ((p[both.f.astype(int) - 1] - both.y) ** 2)).groupby(level=0).mean())["t"]
    out[f"entry_{(late * 4) % 24:02d}:00"] = row
(e.OUT / "delay.json").write_text(json.dumps(out, indent=1))
print(json.dumps(out, indent=1))
