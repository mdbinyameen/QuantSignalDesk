"""Published-late data must stay late, ranges must be calibrated on simulated prices, and estimates must not see the day they cover."""
import numpy as np
import pandas as pd

import direction as t
import improve as m

days = pd.date_range("2026-01-01", periods=9, freq="D", tz="UTC")
s = m.daily(pd.Series([1.0, 2.0], days[[0, 4]]), days, 1)
assert np.isnan(s.iloc[0]) and s.iloc[1] == 1 and s.iloc[4] == 1 and s.iloc[5] == 2

rng = np.random.default_rng(2)
i = pd.date_range("2022-01-01", "2026-06-30 20:00", freq="4h", tz="UTC")
steps = rng.normal(0, .01, (len(i), 8, 6)) * np.linspace(.5, 2, 6)
path = np.cumsum(steps.reshape(-1, 6), axis=0).reshape(len(i), 8, 6)
o = path[:, 0] - steps[:, 0]
wide = lambda q: pd.DataFrame(100 * np.exp(q), i, t.OURS)
d = {"open": wide(o), "high": wide(np.maximum(path.max(1), o)), "low": wide(np.minimum(path.min(1), o)), "close": wide(path[:, -1])}
out, _ = m.ranges(d)
assert all(v["passes"] for v in out.values()), out
assert 3 < out["month_1d"]["average_range_pct"] < 40 and out["month_7d"]["average_range_pct"] > out["month_1d"]["average_range_pct"], out

var, ret, far = m.moves(d)
cut = pd.Timestamp("2024-05-05", tz="UTC")
late = {k: v.copy() for k, v in d.items()}
for v in late.values():
    v.loc[cut:] *= 3
a, b = m.estimates(var, ret), m.estimates(*m.moves(late)[:2])
assert all(np.allclose(a[k].loc[:cut], b[k].loc[:cut], equal_nan=True) for k in a), "an estimate used the day it covers"
print("Data timing and price range checks passed.")
