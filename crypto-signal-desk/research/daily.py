"""Make one lag-risk call per day before its outcome exists, and mark earlier calls against what happened.

  daily.py <store> <cache>

The signal uses candles up to 00:00 UTC. Binance's public archive publishes them hours later, so each call covers the
24 hours from 16:00 UTC that day. <store> is a checkout of the research-data branch and holds calls/, scores.json and
research.json (the app's feed). A saved call is never rewritten.
"""
import io, json, re, sys, urllib.error, urllib.request, zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
import pandas as pd

import engine as e
from download import COLUMNS, get

HERE = Path(__file__).parent
FILES = "https://data.binance.vision/data/futures/um"
SPOT = "https://data-api.binance.vision/api/v3/exchangeInfo?permissions=SPOT"
FIELDS = ["open", "high", "low", "close", "quote_volume", "taker_quote"]
KEEP_DAYS, DAY_MS = 100, 86_400_000
ENTRY, EXIT = 5, 10     # bars after the 20:00 bar: the 16:00 open, and the close 24 hours later
RULES = json.loads((HERE / "rules.json").read_text())


def fetch(kind, name, stamp):
    """Candles from one archive file, or None if Binance has not published it."""
    url = f"{FILES}/{kind}/klines/{name}/4h/{name}-4h-{stamp}.zip"
    try:
        raw = get(url)
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return None
        raise
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        body = z.read(z.namelist()[0])
    frame = pd.read_csv(io.BytesIO(body), header=0 if body[:1].isalpha() else None)
    frame.columns = COLUMNS
    return frame[["open_time"] + FIELDS].assign(contract=name)


def candidates():
    """Contracts known to be coins, plus later listings that Binance also trades as spot coins."""
    skip = set(json.loads((HERE / "not_coins.json").read_text()))
    names = set(json.loads((HERE / "known_coins.json").read_text()))
    names |= {s["symbol"] for s in json.loads(get(SPOT))["symbols"] if s["quoteAsset"] == "USDT"}
    return sorted(n for n in names - skip if re.fullmatch(r"[A-Z0-9]+USDT", n) and n[:-4] not in e.STABLE)


def complete_enough(found, expected, hour):
    """The archive sometimes omits contracts for good, so the later runs accept a gap rather than lose the day."""
    return found >= (.85 if hour >= 13 else .98) * expected


def update(cache, day, hour):
    """Bring the cached candles up to the end of `day`. Returns None while the archive is still incomplete."""
    path = Path(cache) / "candles.parquet"
    old = pd.read_parquet(path) if path.exists() else pd.DataFrame(columns=["open_time"] + FIELDS + ["contract"])
    have = set(zip(old.contract, old.open_time // DAY_MS))
    days = pd.date_range(day - pd.Timedelta(days=KEEP_DAYS - 1), day, freq="D")
    number = lambda when: when.value // 10 ** 6 // DAY_MS
    text = lambda when: when.strftime("%Y-%m-%d")
    with ThreadPoolExecutor(32) as pool:
        def pull(jobs):
            return [f for f in pool.map(lambda job: fetch(*job), jobs) if f is not None]
        if fetch("daily", "BTCUSDT", text(day)) is None:
            return None
        names = candidates()
        newest = pull([("daily", n, text(day)) for n in names if (n, number(day)) not in have])
        live = {f.contract.iloc[0] for f in newest} | {n for n in names if (n, number(day)) in have}
        before = {c for c, d in have if d == number(day - pd.Timedelta(days=1))}
        if not complete_enough(len(live & before), len(before), hour):
            return None
        jobs = []
        for month, inside in pd.Series(days[:-1], index=days[:-1]).groupby(days[:-1].strftime("%Y-%m")):
            whole = month < day.strftime("%Y-%m") and fetch("monthly", "BTCUSDT", month) is not None
            for n in live:
                missing = [x for x in inside if (n, number(x)) not in have]
                if whole and missing:
                    jobs.append(("monthly", n, month))      # also fills days the daily archive omitted
                else:
                    jobs += [("daily", n, text(x)) for x in missing]
        rest = pull(jobs)
    frame = pd.concat([f for f in [old, *newest, *rest] if len(f)]).drop_duplicates(["contract", "open_time"], keep="last")
    frame = frame[frame.open_time >= number(days[0]) * DAY_MS].sort_values(["contract", "open_time"])
    Path(cache).mkdir(parents=True, exist_ok=True)
    frame.to_parquet(path, index=False)
    return frame


def wide(frame):
    frame = frame[frame.quote_volume > 0]
    index = pd.date_range(pd.to_datetime(frame.open_time.min(), unit="ms", utc=True), pd.to_datetime(frame.open_time.max(), unit="ms", utc=True), freq=e.BAR)
    out = {}
    for k in FIELDS:
        table = frame.pivot(index="open_time", columns="contract", values=k).astype(float)
        table.index = pd.to_datetime(table.index, unit="ms", utc=True)
        out[k] = table.reindex(index)
    out["funding"] = pd.DataFrame(np.nan, index, out["close"].columns)      # no frozen weight uses funding
    return out


def call(d, day, now):
    """Score every eligible coin at the close of `day`."""
    bar = day + pd.Timedelta(hours=20)
    ranks, raw = e.signals(d), e.raw_signals(d)
    score = e.blend(ranks, RULES["weights"]).loc[bar].dropna().sort_values()
    if len(score) < e.MIN_COINS:
        raise SystemExit(f"Only {len(score)} coins qualify. Refusing to publish.")
    fifth = np.ceil(score.rank(pct=True) * 5).astype(int)
    start = bar + ENTRY * e.BAR
    if now >= start:
        raise SystemExit("Too late: the outcome window has opened. No call for this day.")
    coins = [{"contract": n, "symbol": re.sub(r"^(1000000|1000|1M)(?=[A-Z])", "", n[:-4]), "fifth": int(fifth[n]),
              "lag": RULES["lag_probability"][fifth[n] - 1], "score": round(float(score[n]), 4), "price": float(d["close"][n].loc[bar]),
              "z": {k: round(float(ranks[k][n].loc[bar]), 3) for k in RULES["weights"]},
              "raw": {k: round(float(raw[k][n].loc[bar]), 5) for k in RULES["weights"]}} for n in score.index]
    return {"date": start.strftime("%Y-%m-%d"), "made_at": now.isoformat(timespec="seconds"), "from": start.isoformat(), "to": (start + 6 * e.BAR).isoformat(), "coins": coins}


def mark(d, made):
    """Compare a call with the outcome. None until the full 24 hours are in the data."""
    start = pd.Timestamp(made["from"])
    last = start + 5 * e.BAR
    if last > d["close"].index[-1]:
        return None
    names = [c["contract"] for c in made["coins"] if c["contract"] in d["close"]]
    result = (d["close"][names].ffill().loc[last] / d["open"][names].loc[start] - 1).dropna()
    lag = (result < result.median()).astype(float)
    info = pd.DataFrame(made["coins"]).set_index("contract").loc[result.index]
    return {"date": made["date"], "coins": len(result), "flagged_lagged": float(lag[info.fifth == 1].mean()),
            "ic": float(info.score.corr(result, method="spearman")), "brier": float(((info.lag - lag) ** 2).mean()),
            "median_return": float(result.median()), "flagged_median_return": float(result[info.fifth == 1].median())}


def scorecard(scores):
    if not scores:
        return {"days": 0}
    s = pd.DataFrame(scores)
    return {"days": len(s), "flagged_lagged_pct": round(100 * float(s.flagged_lagged.mean()), 1), "t": e.summary(s.flagged_lagged - .5)["t"],
            "brier": round(float(s.brier.mean()), 4), "ic": round(float(s.ic.mean()), 4), "last": scores[-1]}


def save(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, separators=(",", ":"), allow_nan=False))


def main(store, cache):
    store, now = Path(store), pd.Timestamp.now(tz="UTC")
    day = now.normalize() - pd.Timedelta(days=1)
    path = store / "calls" / f"{now:%Y-%m-%d}.json"
    if path.exists():
        return print("Today's call is already saved.")
    frame = update(cache, day, now.hour)
    if frame is None:
        return print("Binance has not finished publishing yesterday's candles.")
    d = wide(frame)
    scores = json.loads((store / "scores.json").read_text()) if (store / "scores.json").exists() else []
    done = {s["date"] for s in scores}
    for old in sorted((store / "calls").glob("*.json")):
        if old.stem not in done:
            result = mark(d, json.loads(old.read_text()))
            if result:
                scores.append(result)
    save(store / "scores.json", scores)
    made = call(d, day, pd.Timestamp.now(tz="UTC"))
    save(path, made)
    save(store / "research.json", {**made, "weights": RULES["weights"], "tested": RULES["tested"], "scorecard": scorecard(scores)})
    print("Saved", path.name, len(made["coins"]), "coins;", len(scores), "days marked")


if __name__ == "__main__":
    main(*sys.argv[1:])
