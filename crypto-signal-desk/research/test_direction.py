"""The direction test must find a planted signal, find nothing in noise, and never train on unknown outcomes."""
import numpy as np
import pandas as pd

import direction as t

rng = np.random.default_rng(3)
days = pd.date_range("2022-01-01 20:00", "2026-06-30 20:00", freq="D", tz="UTC")
index = pd.MultiIndex.from_product([days, [f"C{i}" for i in range(12)]])
x = pd.DataFrame(rng.normal(size=(len(index), 3)), index, list("abc"))
paid = pd.Series(0.0, index)
noise = pd.Series(rng.normal(0, .03, len(index)), index)
for ret, found in ((noise, False), (noise + .01 * x.a, True)):
    r = t.score(*t.walk(x, (ret > 0).astype(int).to_numpy(), 6, t.line), ret, paid, 6)
    assert r["passes"] == found, r

seen = []


class Spy:
    def fit(self, a, y): seen.append(a.index.get_level_values(0).max()); return self
    def predict_proba(self, a):
        first = a.index.get_level_values(0).min() + pd.Timedelta(hours=4)
        assert seen[-1] + pd.Timedelta(hours=20 + 4 * 42) <= first, "trained on an outcome that was not known yet"
        return np.full((len(a), 2), .5)


t.walk(x, np.ones(len(x), int), 42, Spy)
i = pd.date_range("2026-01-01", periods=80, freq="4h", tz="UTC")
o = pd.DataFrame({"A": np.arange(80) + 100.0}, i)
price, _ = t.outcome({"open": o, "close": o + .5, "funding": o * 0}, 6)
midnight = pd.Timestamp("2026-01-02 20:00", tz="UTC")
want = (o.A[pd.Timestamp("2026-01-04 12:00", tz="UTC")] + .5) / o.A[pd.Timestamp("2026-01-03 16:00", tz="UTC")] - 1
assert abs(price.A[midnight] - want) < 1e-12
print("Direction checks passed.")
