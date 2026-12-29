"""Fails when a frame of the macrobenchmark needed longer than a 120 Hz phone has for it.

./gradlew :benchmark:connectedBenchmarkReleaseAndroidTest && python3 tools/frame_gate.py
"""
import glob, json, sys

LIMIT = float(sys.argv[1]) if len(sys.argv) > 1 else 8.3
bad = seen = 0
for path in glob.glob("benchmark/build/outputs/connected_android_test_additional_output/**/*benchmarkData.json", recursive=True):
    for b in json.load(open(path))["benchmarks"]:
        for name, m in b.get("sampledMetrics", {}).items():
            if name != "frameDurationCpuMs":
                continue
            seen += 1
            late = m["P95"] > LIMIT
            bad += late
            print(f"{'LATE' if late else 'ok  '} {b['name']}: P50 {m['P50']:.1f} ms, P95 {m['P95']:.1f} ms")
if not seen:
    sys.exit("No measurements found. Run the benchmark on a phone first.")
sys.exit(bool(bad))
