"""Classic chart patterns on daily candles, and how often each one was followed by what textbooks say. Planned in PLAN_V4.md.

  patterns.py             Runs the planned test once.
  patterns.py java FILE   Writes the measured results as the app's PatternStats.java.
  patterns.py fixture FILE  Writes the candles and events that the app's Java version must reproduce.
"""
import csv, json, sys
from pathlib import Path

import numpy as np
import pandas as pd

import engine as e

# name: (text for the app, direction the textbooks expect)
PATTERNS = {
    "doji_after_rise": ("Doji after a rise", -1), "doji_after_fall": ("Doji after a fall", 1), "hammer": ("Hammer", 1), "hanging_man": ("Hanging man", -1),
    "shooting_star": ("Shooting star", -1), "inverted_hammer": ("Inverted hammer", 1), "bullish_engulfing": ("Bullish engulfing", 1), "bearish_engulfing": ("Bearish engulfing", -1),
    "piercing_line": ("Piercing line", 1), "dark_cloud": ("Dark cloud cover", -1), "bullish_harami": ("Bullish harami", 1), "bearish_harami": ("Bearish harami", -1),
    "morning_star": ("Morning star", 1), "evening_star": ("Evening star", -1), "white_soldiers": ("Three white soldiers", 1), "black_crows": ("Three black crows", -1),
    "breakout_up": ("Close above the 20-day high", 1), "breakout_down": ("Close below the 20-day low", -1),
    "breakout_up_volume": ("Close above the 20-day high on high volume", 1), "breakout_down_volume": ("Close below the 20-day low on high volume", -1),
    "golden_cross": ("Golden cross, 50 over 200 days", 1), "death_cross": ("Death cross, 50 under 200 days", -1), "rsi_oversold": ("RSI fell below 30", 1), "rsi_overbought": ("RSI rose above 70", -1),
    "macd_up": ("MACD crossed up", 1), "macd_down": ("MACD crossed down", -1), "double_bottom": ("Double bottom", 1), "double_top": ("Double top", -1),
    "inverse_shoulders": ("Inverse head and shoulders", 1), "head_shoulders": ("Head and shoulders", -1), "bullish_divergence": ("Bullish RSI divergence", 1), "bearish_divergence": ("Bearish RSI divergence", -1),
    "spring": ("Wyckoff spring: false break of the 20-day low", 1), "upthrust": ("Wyckoff upthrust: false break of the 20-day high", -1),
    "value_up": ("Close above the 60-day value area", 1), "value_down": ("Close below the 60-day value area", -1), "cloud_up": ("Close above the Ichimoku cloud", 1), "cloud_down": ("Close below the Ichimoku cloud", -1),
    "pullback_up": ("Pullback ended in an uptrend", 1), "pullback_down": ("Bounce ended in a downtrend", -1)}
WING = 3        # days on each side that confirm a swing point


def sma(x, n):
    out = np.full(len(x), np.nan)
    if len(x) >= n:
        total = np.cumsum(np.r_[0.0, x])
        out[n - 1:] = (total[n:] - total[:-n]) / n
    return out


def ema(x, n):
    out, k = x.astype(float).copy(), 2 / (n + 1)
    for i in range(1, len(x)):
        out[i] = k * x[i] + (1 - k) * out[i - 1]
    return out


def rsi(c, n=14):
    out = np.full(len(c), np.nan)
    up = down = 0.0
    for i in range(1, len(c)):
        m = c[i] - c[i - 1]
        if i <= n:
            up, down = up + max(m, 0) / n, down + max(-m, 0) / n
        else:
            up, down = (up * (n - 1) + max(m, 0)) / n, (down * (n - 1) + max(-m, 0)) / n
        if i >= n:
            out[i] = 50 if up + down == 0 else 100 * up / (up + down)
    return out


def value_area(h, l, v, bins=24):
    """Volume by price: (busiest price, low and high of the area holding 70% of volume). Each day's volume is spread over its range."""
    low, high = l.min(), h.max()
    if not high > low:
        return low, low, high
    step, total = (high - low) / bins, np.zeros(bins)
    for a, b, x in zip(l, h, v):
        i, j = min(bins - 1, int((a - low) / step)), min(bins - 1, int((b - low) / step))
        total[i:j + 1] += x / (j - i + 1)
    i = j = poc = int(total.argmax())
    inside, goal = total[poc], .7 * total.sum()
    while inside < goal and (i > 0 or j < bins - 1):
        below, above = total[i - 1] if i > 0 else -1, total[j + 1] if j < bins - 1 else -1
        if above >= below:
            j += 1
            inside += above
        else:
            i -= 1
            inside += below
    return low + (poc + .5) * step, low + i * step, low + (j + 1) * step


def detect(o, h, l, c, v):
    """Every pattern completed at each close, as {name: boolean array}. Uses nothing later than that close."""
    n = len(c)
    hit = {k: np.zeros(n, bool) for k in PATTERNS}
    body, span, green = np.abs(c - o), h - l, c > o
    upper, lower = h - np.maximum(o, c), np.minimum(o, c) - l
    usual, m10, m50, m200, r = sma(body, 14), sma(c, 10), sma(c, 50), sma(c, 200), rsi(c)
    volume, m20 = sma(v, 20), sma(c, 20)
    centre = lambda t, n: (h[t - n + 1:t + 1].max() + l[t - n + 1:t + 1].min()) / 2
    cloud = lambda t: ((centre(t - 26, 9) + centre(t - 26, 26)) / 2, centre(t - 26, 52))
    macd = ema(c, 12) - ema(c, 26)
    gap = macd - ema(macd, 9)
    swing = lambda t: 0 if t < 9 else -1 if c[t] < m10[t] and c[t] < c[t - 5] else 1 if c[t] > m10[t] and c[t] > c[t - 5] else 0
    highs, lows = [], []        # confirmed swing points: indexes
    done = {}
    for t in range(20, n):
        before = swing(t - 1)
        if span[t] > 0:
            if body[t] <= .1 * span[t]:
                hit["doji_after_rise"][t], hit["doji_after_fall"][t] = before == 1, before == -1
            elif lower[t] >= 2 * body[t] and upper[t] <= .1 * span[t]:
                hit["hammer"][t], hit["hanging_man"][t] = before == -1, before == 1
            elif upper[t] >= 2 * body[t] and lower[t] <= .1 * span[t]:
                hit["inverted_hammer"][t], hit["shooting_star"][t] = before == -1, before == 1
        p, long = t - 1, body[t - 1] > usual[t - 1]
        # Crypto never closes, so each day opens at the last close. Textbook gaps are not required.
        middle = (o[p] + c[p]) / 2
        if green[t] and not green[p] and before == -1:
            hit["bullish_engulfing"][t] = c[t] >= o[p] and body[t] > body[p] > 0
            hit["piercing_line"][t] = long and middle < c[t] < o[p]
            hit["bullish_harami"][t] = long and 0 < body[t] <= .5 * body[p]
        if not green[t] and green[p] and before == 1:
            hit["bearish_engulfing"][t] = c[t] <= o[p] and body[t] > body[p]
            hit["dark_cloud"][t] = long and o[p] < c[t] < middle
            hit["bearish_harami"][t] = long and 0 < body[t] <= .5 * body[p]
        q, old = t - 2, swing(t - 3)
        small = body[q] > usual[q] and body[p] < .3 * body[q]
        hit["morning_star"][t] = small and not green[q] and green[t] and c[t] > (o[q] + c[q]) / 2 and old == -1
        hit["evening_star"][t] = small and green[q] and not green[t] and c[t] < (o[q] + c[q]) / 2 and old == 1
        three = range(t - 2, t + 1)
        if old == -1 and all(green[i] and body[i] > .7 * usual[i] and upper[i] <= .25 * span[i] for i in three):
            hit["white_soldiers"][t] = True
        if old == 1 and all(not green[i] and body[i] > .7 * usual[i] and lower[i] <= .25 * span[i] for i in three):
            hit["black_crows"][t] = True
        if t > 20:
            top, bottom = h[t - 20:t].max(), l[t - 20:t].min()
            busy = v[t] >= 1.5 * volume[t - 1]
            if c[t] > top and not c[t - 1] > h[t - 21:t - 1].max():
                hit["breakout_up_volume" if busy else "breakout_up"][t] = True
            if c[t] < bottom and not c[t - 1] < l[t - 21:t - 1].min():
                hit["breakout_down_volume" if busy else "breakout_down"][t] = True
        if t >= 200:
            hit["golden_cross"][t] = m50[t] > m200[t] and m50[p] <= m200[p]
            hit["death_cross"][t] = m50[t] < m200[t] and m50[p] >= m200[p]
        hit["rsi_oversold"][t], hit["rsi_overbought"][t] = r[t] < 30 <= r[p], r[t] > 70 >= r[p]
        if t >= 60:
            hit["macd_up"][t], hit["macd_down"][t] = gap[t] > 0 >= gap[p], gap[t] < 0 <= gap[p]
        if t >= 22:
            floor, ceiling = l[t - 22:t - 2].min(), h[t - 22:t - 2].max()
            hit["spring"][t] = l[t - 2:t + 1].min() < floor and c[p] <= floor < c[t]
            hit["upthrust"][t] = h[t - 2:t + 1].max() > ceiling and c[p] >= ceiling > c[t]
        if t >= 60:
            _, bottom, top = value_area(h[t - 60:t], l[t - 60:t], v[t - 60:t])
            hit["value_up"][t], hit["value_down"][t] = c[t] > top >= c[p], c[t] < bottom <= c[p]
            up, down = m50[t] > m50[t - 10] and c[t] > m50[t], m50[t] < m50[t - 10] and c[t] < m50[t]
            hit["pullback_up"][t], hit["pullback_down"][t] = up and c[p] < m20[p] and c[t] > m20[t], down and c[p] > m20[p] and c[t] < m20[t]
        if t >= 78:
            now, past = cloud(t), cloud(p)
            hit["cloud_up"][t], hit["cloud_down"][t] = c[t] > max(now) and c[p] <= max(past), c[t] < min(now) and c[p] >= min(past)
        # A swing point is known only WING days later.
        k = t - WING
        window = slice(k - WING, t + 1)
        if h[k] == h[window].max() and (not highs or k - highs[-1] > WING):
            highs.append(k)
            if len(highs) > 1 and k - highs[-2] <= 60:
                hit["bearish_divergence"][t] = h[k] > h[highs[-2]] and r[k] < r[highs[-2]] - 3
        if l[k] == l[window].min() and (not lows or k - lows[-1] > WING):
            lows.append(k)
            if len(lows) > 1 and k - lows[-2] <= 60:
                hit["bullish_divergence"][t] = l[k] < l[lows[-2]] and r[k] > r[lows[-2]] + 3
        for name, points, edge, other, sign in (("double_top", highs, h, l, 1), ("double_bottom", lows, l, h, -1)):
            if len(points) > 1:
                a, b = points[-2:]
                neck = other[a:b + 1].min() if sign == 1 else other[a:b + 1].max()
                deep = sign * (min(sign * edge[a], sign * edge[b]) * sign / neck - 1)
                if 10 <= b - a <= 60 and t - b <= 30 and abs(edge[a] / edge[b] - 1) <= .03 and deep >= .08 and sign * c[t] < sign * neck and done.get(name) != b:
                    hit[name][t], done[name] = True, b
        for name, points, edge, other, sign in (("head_shoulders", highs, h, l, 1), ("inverse_shoulders", lows, l, h, -1)):
            if len(points) > 2:
                a, m, b = points[-3:]
                neck = other[a:b + 1].min() if sign == 1 else other[a:b + 1].max()
                head = sign * (edge[m] / edge[a] - 1) >= .03 and sign * (edge[m] / edge[b] - 1) >= .03
                if head and b - a <= 90 and t - b <= 30 and abs(edge[a] / edge[b] - 1) <= .05 and sign * c[t] < sign * neck and done.get(name) != b:
                    hit[name][t], done[name] = True, b
    return hit


def daily(d):
    """UTC days with all six four-hour candles."""
    day = d["close"].index.floor("D")
    g = lambda k: d[k].groupby(day)
    full = g("close").count() == 6
    return {"open": g("open").first().where(full), "high": g("high").max().where(full), "low": g("low").min().where(full), "close": g("close").last().where(full), "volume": g("quote_volume").sum().where(full)}


def main():
    d = e.load()
    x = daily(d)
    ok = e.eligible(d)
    ok = ok[ok.index.hour == 20]
    ok.index = ok.index.floor("D")
    ok = ok.reindex(x["close"].index).fillna(False).astype(bool)
    last = d["close"].ffill()
    last = last[last.index.hour == 20]
    last.index = last.index.floor("D")
    future, middle, usual = {}, {}, {}
    # Any pattern tends to appear on jumpy coins, which lag anyway. Compare each case with coins of similar volatility that day.
    fifth = np.ceil(np.log(x["close"]).diff().rolling(30, min_periods=20).std().where(ok).rank(axis=1, pct=True) * 5)
    for hold in (1, 7):
        ret = last.shift(-hold) / x["close"] - 1
        ret.iloc[-hold:] = np.nan
        future[hold] = ret.where(ok)
        middle[hold] = future[hold].median(axis=1)
        better = future[hold].gt(middle[hold], axis=0).astype(float).where(future[hold].notna())
        usual[hold] = sum((better.where(fifth == q).mean(axis=1).to_numpy()[:, None] * (fifth == q)) for q in range(1, 6)).where(fifth.notna())
    found = {k: [] for k in PATTERNS}
    for coin in ok.columns[ok.any()]:
        frame = pd.DataFrame({k: x[k][coin] for k in x}).dropna()
        # A gap in trading would join two unrelated periods.
        for _, part in frame.groupby((frame.index.to_series().diff() != pd.Timedelta(days=1)).cumsum()):
            if len(part) < 60:
                continue
            hits = detect(*(part[k].to_numpy() for k in ("open", "high", "low", "close", "volume")))
            for k, h in hits.items():
                found[k] += [(t, coin) for t in part.index[h] if ok.at[t, coin]]
    split, report = e.SPLIT, {}
    for k, cases in found.items():
        text, expected = PATTERNS[k]
        row = {"text": text, "expected": expected, "cases": len(cases)}
        for hold in (1, 7):
            s = pd.DataFrame([(t, future[hold].at[t, coin], middle[hold].at[t], usual[hold].at[t, coin]) for t, coin in cases], columns=["day", "ret", "mid", "usual"]).dropna()
            better = (s.ret > s.mid).astype(float).groupby(s.day).mean() - .5
            fair = ((s.ret > s.mid) - s.usual).groupby(s.day).mean()
            strict = e.summary(fair)["t"]
            stat, halves = e.summary(better), [better[better.index < split].mean(), better[better.index >= split].mean()]
            t = stat["t"]
            steady = t is not None and np.sign(halves[0]) == np.sign(halves[1]) == np.sign(better.mean())
            verdict = "too few cases" if len(s) < 100 or t is None else "no clear effect" if abs(t) <= 3.42 or not steady or abs(strict) <= 3.42 or np.sign(strict) != np.sign(t) else "worked" if np.sign(t) == expected else "opposite"
            row[f"{hold}d"] = {"beat_pct": round(50 + 100 * float(better.mean()), 1) if len(better) else None, "rose_pct": round(100 * float((s.ret > 0).mean()), 1) if len(s) else None,
                               "median_pct": round(100 * float(s.ret.median()), 2) if len(s) else None, "t": None if t is None else round(t, 1), "against_similar_pct": round(100 * float(fair.mean()), 1), "against_similar_t": None if strict is None else round(strict, 1), "verdict": verdict}
        report[k] = row
        print(f"{text:46}{len(cases):6}", *(f"| {h}: beat {row[h]['beat_pct']} rose {row[h]['rose_pct']} t {row[h]['t']} similar {row[h]['against_similar_pct']:+} t {row[h]['against_similar_t']} {row[h]['verdict']}" for h in ("1d", "7d")))
    base = {f"{h}d": round(100 * float((future[h].stack() > 0).mean()), 1) for h in (1, 7)}
    print("any coin rose", base)
    (e.OUT / "patterns.json").write_text(json.dumps({"any_coin_rose_pct": base, "patterns": report}, indent=1))


def sample(seed=11, n=900):
    rng = np.random.default_rng(seed)
    c = 100 * np.exp(np.cumsum(rng.normal(0, .035, n) + .02 * np.sin(np.arange(n) / 9)))
    o = np.r_[100, c[:-1]]
    h, l = np.maximum(o, c) * (1 + rng.exponential(.01, n)), np.minimum(o, c) * (1 - rng.exponential(.01, n))
    return [np.round(x, 6) for x in (o, h, l, c, rng.lognormal(10, .5, n))]


def fixture(path):
    data = sample()
    hits = detect(*data)
    with open(path, "w", newline="") as f:
        w = csv.writer(f, lineterminator="\n")
        for i, r in enumerate(zip(*data)):
            w.writerow([*map(repr, map(float, r)), " ".join(k for k in PATTERNS if hits[k][i])])


def java(path):
    rows = json.loads((e.OUT / "patterns.json").read_text())["patterns"]
    line = lambda k, r: f'        {{"{k}", "{r["text"]}", "{r["expected"]}", "{r["cases"]}", "{r["1d"]["beat_pct"]:.0f}", "{r["1d"]["verdict"]}", "{r["7d"]["beat_pct"]:.0f}", "{r["7d"]["verdict"]}"}}'
    path.write_text("package app.signals.cryptodesk;\n\n/** Written by research/patterns.py. Name, text, textbook direction, cases, then percent beating the middle coin and verdict over 1 and 7 days. */\n"
                    "final class PatternStats {\n    static final String[][] ROWS = {\n" + ",\n".join(line(k, r) for k, r in rows.items()) + "\n    };\n}\n")


if __name__ == "__main__":
    {"fixture": lambda: fixture(Path(sys.argv[2])), "java": lambda: java(Path(sys.argv[2]))}.get("".join(sys.argv[1:2]), main)()
