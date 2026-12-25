#!/usr/bin/env bash
# PL-0.7 LAT2: where do the 187us come from?
# LAT1 alone was 223us median (f5e88e5a); 0.114.0 alone was
# ~410us. This alternates the latency class alone between
# the LAT1 tree and today, five counted runs each after one
# warmup, and also prints the graph G-11 number
# (DikcizGraphLatencyTest) on today's tree.
# Measuring code only: a fix is its own unit (Sonnet high if
# one cause is worth 78us or more).
# Run alone on juju-vm: no parallel gate.
set -euo pipefail

LAT1_REF="${LAT1_REF:-f5e88e5a}"
TODAY_REF="${TODAY_REF:-HEAD}"
RUNS="${RUNS:-5}"
WORK="${LAT2_WORK:-/tmp/lat2}"
mkdir -p "$WORK"

run_latency() {
  ref="$1"; label="$2"; n="$3"
  dir="$WORK/$label"
  if [ ! -d "$dir" ]; then
    git worktree add --detach "$dir" "$ref" >/dev/null
  fi
  (cd "$dir" && ./gradlew :app:cleanTestDikcizDebugUnitTest \
    :app:testDikcizDebugUnitTest \
    --tests "org.fossify.home.dikciz.eval.DikcizSearchEvalGateTest" \
    -Dkotlin.incremental=false --max-workers=2 --no-daemon \
    >"$WORK/$label-$n.log" 2>&1)
  grep -h "P5A_LATENCY" "$WORK/$label-$n.log" | tail -1 || \
    grep -rh "P5A_LATENCY" "$dir/app/build/test-results" 2>/dev/null | tail -1 || true
  echo "$label run $n done"
}

run_latency "$LAT1_REF" lat1 warmup
run_latency "$TODAY_REF" today warmup
for i in $(seq 1 "$RUNS"); do
  run_latency "$LAT1_REF" lat1 "$i"
  run_latency "$TODAY_REF" today "$i"
done

echo "--- graph G-11 (today) ---"
(cd "$WORK/today" && ./gradlew :app:testDikcizDebugUnitTest \
  --tests "org.fossify.home.dikciz.DikcizGraphLatencyTest" \
  -Dkotlin.incremental=false --max-workers=2 --no-daemon \
  >"$WORK/graph.log" 2>&1) && echo "graph latency test EXIT[0]" || echo "graph latency test FAILED"
grep -rh "GRAPH_LATENCY\|median" "$WORK/graph.log" | tail -5 || true
echo "logs in $WORK"
