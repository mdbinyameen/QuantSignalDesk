"""Download the extra data planned in PLAN_V6.md into catalog/extra. Safe to rerun: finished files are kept."""
import json, sys, time, urllib.error, urllib.request
from concurrent.futures import ThreadPoolExecutor

import pandas as pd

import download as d

COINS = "BTC ETH SOL XRP BNB DOGE ADA AVAX LINK LTC DOT TRX BCH NEAR SUI TAO HYPE PUMP UNI AAVE".split()
OUT = d.OUT / "extra"


def candles(kind, coin):
    path = OUT / f"{kind}_{coin}.parquet"
    if path.exists():
        return 0
    folder = "data/spot/monthly/klines" if kind == "spot" else "data/futures/um/monthly/premiumIndexKlines"
    keys = [k for k in d.listing(f"{folder}/{coin}USDT/4h/", False) if k.endswith(".zip") and "2020-10" <= k[-11:-4] <= d.LAST]
    if not keys:
        return 0
    x = pd.concat([d.table(k, d.COLUMNS) for k in keys])
    # Spot files switched from milliseconds to microseconds in 2025.
    x["open_time"] = x.open_time.where(x.open_time < 1e14, x.open_time // 1000).astype("int64")
    x[["open_time", "close", "quote_volume", "taker_quote"]].drop_duplicates("open_time").sort_values("open_time").to_parquet(path, index=False)
    return len(keys)


def dvol(coin):
    rows, end = [], int(time.time() * 1000)
    while end:
        r = json.loads(d.get(f"https://www.deribit.com/api/v2/public/get_volatility_index_data?currency={coin}&start_timestamp=1609459200000&end_timestamp={end}&resolution=1D"))["result"]
        rows, end = r["data"] + rows, r.get("continuation")
    pd.DataFrame(rows, columns=["time", "open", "high", "low", "close"]).drop_duplicates("time").to_parquet(OUT / f"dvol_{coin}.parquet", index=False)
    return 1


def chain(coin):
    rows, url = [], f"https://community-api.coinmetrics.io/v4/timeseries/asset-metrics?assets={coin.lower()}&metrics=CapMVRVCur,AdrActCnt,TxCnt,FlowInExUSD,FlowOutExUSD&frequency=1d&start_time=2020-06-01&page_size=5000"
    while url:
        r = json.loads(d.get(url))
        rows, url = rows + r["data"], r.get("next_page_url")
    pd.DataFrame(rows).to_parquet(OUT / f"chain_{coin}.parquet", index=False)
    return 1


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(16) as pool:
        jobs = {f"{k} {c}": pool.submit(candles, k, c) for c in COINS for k in ("spot", "premium")}
        jobs |= {f"{f.__name__} {c}": pool.submit(f, c) for c in ("BTC", "ETH") for f in (dvol, chain)}
        for name, job in jobs.items():
            try:
                print(name, job.result(), flush=True)
            except Exception as error:
                print(name, "FAILED", repr(error)[:200], getattr(error, "read", lambda: b"")()[:300], flush=True)
    print("finished")
