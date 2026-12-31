#!/usr/bin/env bash
# Run the plain-Java tests. Needs only a JDK.
set -euo pipefail
cd "$(dirname "$0")/.."
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
javac -encoding UTF-8 -d "$out" src/app/signals/cryptodesk/{SignalMath,PaperForecast,Research,Technical,Movers,LagRisk,DeepDive,Depth,Plan,Patterns,PatternStats,Leverage,PriceRange,ChanceTable,Indicators}.java test/{SignalMathTest,PaperForecastTest,ResearchTest,MoversTest,LagRiskTest,DepthTest,PlanTest,PatternsTest,LeverageTest,PriceRangeTest,IndicatorsTest}.java
for name in SignalMathTest PaperForecastTest ResearchTest MoversTest LagRiskTest DepthTest PlanTest PatternsTest LeverageTest PriceRangeTest IndicatorsTest; do java -cp "$out" "app.signals.cryptodesk.$name"; done
