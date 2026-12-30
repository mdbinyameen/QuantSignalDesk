"""Hand-made candles must trigger the right pattern, and no pattern may depend on later days."""
import numpy as np

import patterns as p

data = p.sample()
full = p.detect(*data)
for cut in (300, 555, 777):
    part = p.detect(*(x[:cut] for x in data))
    assert all((full[k][:cut] == part[k]).all() for k in full), "a pattern used later data"
counts = {k: int(x.sum()) for k, x in full.items()}
assert sum(v > 0 for v in counts.values()) >= 34, counts


def series(closes, wick=.002):
    c = np.array(closes, float)
    o = np.r_[c[0], c[:-1]]
    return [o, np.maximum(o, c) * (1 + wick), np.minimum(o, c) * (1 - wick), c, np.full(len(c), 1000.0)]


def last(d):
    return {k for k, x in p.detect(*d).items() if x[-1]}


fall = list(np.linspace(130, 100, 40))
assert "bullish_engulfing" in last(series(fall + [102])) and "bearish_engulfing" in last(series([230 - x for x in fall] + [128]))
d = series(fall + [100.8])
d[2][-1] = 97       # long lower shadow
assert "hammer" in last(d) and "hanging_man" not in last(d)
d = series(fall + [100.01])
d[1][-1], d[2][-1] = 101, 99
assert "doji_after_fall" in last(d)
flat = [100 + (i % 2) * .5 for i in range(60)]
d = series(flat + [103])
assert "breakout_up" in last(d)
d[4][-1] = 2000
assert "breakout_up_volume" in last(d) and "breakout_up" not in last(d)
legs = lambda points: sum((list(np.linspace(a, b, 9))[1:] for a, b in zip(points, points[1:])), [points[0]])
top = p.detect(*series([100] * 25 + legs([100, 120, 105, 120, 95])))
assert top["double_top"].sum() == 1 and not top["double_bottom"].any()
assert p.detect(*series([100] * 25 + legs([100, 115, 105, 125, 105, 115, 95])))["head_shoulders"].sum() == 1
assert p.detect(*series([100] * 25 + legs([100, 85, 95, 75, 95, 85, 105])))["inverse_shoulders"].sum() == 1
floor = [100 + (i % 2) * .5 for i in range(60)]
assert "spring" in last(series(floor + [97, 101])) and "upthrust" in last(series(floor + [104, 100.2]))
assert "value_up" in last(series(floor + [100.25, 103])) and "value_down" in last(series(floor + [100.25, 97]))
poc, low, high = p.value_area(np.array([10.0, 20, 11]), np.array([9.0, 10, 10]), np.array([50.0, 10, 100]))
assert 10 <= poc <= 11 and low < poc < high < 20
assert "pullback_up" in last(series(list(np.linspace(100, 160, 80)) + [150, 146, 158]))
assert "cloud_up" in last(series([100 + (i % 2) for i in range(90)] + [100.2, 110]))
print("Chart pattern checks passed.")
