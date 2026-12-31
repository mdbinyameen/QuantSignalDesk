"""Chances must be honest on simulated prices whose volatility changes, and must not see the days they cover."""
import numpy as np
import pandas as pd

import chances as c
import direction as t

assert c.chance(np.array([1.0, 2, 3, 4]), 3) == .5 and c.chance(np.array([1.0, 2]), 5) == 0
rng = np.random.default_rng(4)
i = pd.date_range("2022-01-01", "2026-06-30 20:00", freq="4h", tz="UTC")
# Volatility drifts slowly, so it can be estimated from the past.
wave = np.exp(.5 * np.sin(np.arange(len(i)) / 6 / 40)[:, None] + np.linspace(-.3, .3, 6))
steps = rng.normal(0, .006, (len(i), 8, 6)) * wave[:, None, :]
path = np.cumsum(steps.reshape(-1, 6), axis=0).reshape(len(i), 8, 6)
path -= path.mean()
o = path[:, 0] - steps[:, 0]
wide = lambda q: pd.DataFrame(100 * np.exp(q), i, t.OURS)
d = {"open": wide(o), "high": wide(np.maximum(path.max(1), o)), "low": wide(np.minimum(path.min(1), o)), "close": wide(path[:, -1])}
out = c.test(d)
assert out["1d_up_5"]["passes"] and out["1d_down_5"]["passes"], out["1d_up_5"]
start = pd.Timestamp("2025-03-03 12:00", tz="UTC")
later = {k: v.copy() for k, v in d.items()}
for v in later.values():
    v.loc[start:] *= 2
cols = ["range_1d", "range_7d", "range_30d"]
assert np.allclose(c.table(d, 1).loc[start][cols], c.table(later, 1).loc[start][cols]), "an input used the day it covers"
print("Chance checks passed.")
