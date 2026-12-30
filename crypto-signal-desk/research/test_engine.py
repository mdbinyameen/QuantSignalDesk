"""Checks on synthetic data: no look-ahead, exact timing, delisting, costs, and detection of a planted signal."""
import numpy as np
import pandas as pd

import engine as e


def fake(n=1500, coins=40, edge=0.0, seed=1):
    rng = np.random.default_rng(seed)
    index = pd.date_range("2022-01-01", periods=n, freq="4h", tz="UTC")
    names = [f"C{i}USDT" for i in range(coins)]
    ret = rng.normal(0, .01, (n, coins))
    if edge:
        for t in range(1, n):
            ret[t] -= edge * ret[t - 1]
    close = pd.DataFrame(100 * np.exp(ret.cumsum(axis=0)), index, names)
    volume = pd.DataFrame(rng.uniform(5e6, 1e7, (n, coins)), index, names)
    return {"open": close.shift(1).fillna(100), "close": close, "high": close * 1.001, "low": close * .999, "quote_volume": volume,
            "taker_quote": volume * rng.uniform(.4, .6, (n, coins)), "funding": pd.DataFrame(1e-4, index[::2], names).reindex(index)}


d = fake()
cut = {k: x.iloc[:1200] for k, x in d.items()}
full, part = e.signals(d), e.signals(cut)
for k in full:
    pd.testing.assert_frame_equal(full[k].iloc[:1200], part[k], obj=f"{k} uses future data")
    assert part[k].iloc[-1].notna().all(), k

price, paid = e.forward(d, 6)
x = "C3USDT"
assert np.isclose(price[x].iloc[700], d["close"][x].iloc[706] / d["open"][x].iloc[701] - 1)
assert np.isclose(paid[x].iloc[700], d["funding"][x].iloc[702:707].sum())
assert price.iloc[-6:].isna().all().all()

dead = {k: v.copy() for k, v in d.items()}
for v in dead.values():
    v.loc[v.index[803]:, x] = np.nan
price, _ = e.forward(dead, 6)
assert np.isclose(price[x].iloc[800], d["close"][x].iloc[802] / d["open"][x].iloc[801] - 1), "a delisted coin must keep its loss"
assert e.eligible(dead)[x].iloc[802] and not e.eligible(dead)[x].iloc[803]

end = d["close"].index[-1] + e.BAR
noise = e.evaluate(e.signals(d)["reversal_4h"], d, "4h", d["close"].index[0], end, None)[0]
assert abs(noise["ic"]["t"]) < 3, noise["ic"]
planted = fake(edge=.2)
found = e.evaluate(e.signals(planted)["reversal_4h"], planted, "4h", d["close"].index[0], end, None)[0]
assert found["ic"]["t"] > 10 and found["monotonicity"] > .9, found["ic"]
assert found["long_only_spot_80bp"]["mean_pct"] < found["long_only_spot_38bp"]["mean_pct"] < found["bucket_mean_pct"][-1]
assert found["top_fifth"]["beat_median_pct"] > 55 > 45 > found["bottom_fifth"]["beat_median_pct"]
flat = e.beats(price, e.eligible(d), e.eligible(d))
assert abs(flat["beat_median_pct"] - 50) < 1.5, flat
print("Engine checks passed.")
