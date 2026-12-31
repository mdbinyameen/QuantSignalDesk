#!/usr/bin/env bash
# Wait for Binance's archive, then save both engines' calls. GitHub starts scheduled jobs hours late or not at all,
# so any start during the day must be enough.
#   make_calls.sh <store> <cache>
set -uo pipefail
cd "$(dirname "$0")"
store=$1 cache=$2 pause=${PAUSE:-900}
minutes() { local t; t=$(date -u +%H:%M); echo $((10#${t%:*} * 60 + 10#${t#*:})); }
begin=$SECONDS today=$(date -u +%F) broken=0
while :; do
  if [ ! -f "$store/calls/$today.json" ] || [ ! -f "$store/calls2/$today.json" ]; then
    [ "$(minutes)" -lt 945 ] || { echo "No complete set of calls for $today: the 16:00 UTC window is about to open."; exit 1; }
  fi
  # One engine failing must not stop the other. The job still ends as failed.
  python -W ignore daily.py "$store" "$cache" || broken=1
  python -W ignore daily2.py "$store" "$cache" || broken=1
  # The pretend account of PLAN_PAPER.md trades on the saved call. It does nothing without one.
  python paper.py "$store" || broken=1
  git -C "$store" add -A
  if ! git -C "$store" diff --cached --quiet; then
    git -C "$store" commit -q -m "Lag-risk call $today" && git -C "$store" push -q origin research-data || exit 1
    ${PUBLISH:-true}
  fi
  [ -f "$store/calls/$today.json" ] && [ -f "$store/calls2/$today.json" ] && exit $broken
  [ $broken = 0 ] || exit 1
  # A runner may work for six hours. A later start takes over from here.
  [ $((SECONDS - begin)) -lt 19800 ] || { echo "Stopping before the runner's time limit."; exit 0; }
  sleep "$pause"
done
