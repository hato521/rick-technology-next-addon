import argparse
import csv
import hashlib
import json
import os
import platform
from pathlib import Path
import statistics
import subprocess

ROOT = Path(__file__).resolve().parent.parent
JAVA = "java"
PACKAGE = "cn.zzydd.ricktechnology.addon.upgrade.ModuleClockBenchmark"


def classpath(project):
    args = [json.loads(line) for line in (project / "build/test-module-inventory.args").read_text().splitlines()]
    return args[args.index("-cp") + 1]


def java(arguments, argument_file, cwd):
    argument_file.write_text("\n".join(json.dumps(str(arg)) for arg in arguments), encoding="utf-8")
    result = subprocess.run([JAVA, "@" + str(argument_file)], cwd=cwd, text=True, encoding="utf-8", errors="replace", stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    return result


def main():
    global JAVA
    parser = argparse.ArgumentParser()
    parser.add_argument("--baseline", required=True, type=Path, help="Fully built unmodified 1.4.2 source directory")
    parser.add_argument("--current", type=Path, default=ROOT, help="Fully built current source directory")
    parser.add_argument("--java", default="java")
    parser.add_argument("--rounds", type=int, default=7)
    parser.add_argument("--scale", type=int, default=4)
    parser.add_argument("--only", choices=["baseline142","current143"])
    parser.add_argument("--output", type=Path, default=ROOT / "dist/refill-benchmark")
    args = parser.parse_args()
    if args.rounds<1 or args.scale<1:parser.error("rounds and scale must be positive")
    JAVA=args.java
    PROJECTS={"baseline142":args.baseline.resolve(),"current143":args.current.resolve()}
    destination = args.output.resolve()
    destination.mkdir(parents=True, exist_ok=True)
    classes = destination / "classes"
    classes.mkdir(exist_ok=True)
    source = PROJECTS["current143"] / "src/test/java" / (PACKAGE.replace(".", "/") + ".java")
    compiled = java(["com.sun.tools.javac.Main", "--release", "17", "-encoding", "UTF-8", "-proc:none", "-cp", classpath(PROJECTS["baseline142"]), "-d", classes, source], destination / "compile.args", ROOT)
    (destination / "compile.log").write_text(compiled.stdout, encoding="utf-8")
    if compiled.returncode:
        raise SystemExit(compiled.stdout)
    fingerprint = {}
    versions = [args.only] if args.only else list(PROJECTS)
    for version in versions:
        build = PROJECTS[version] / "build"
        for path in [build / "test-forge-inventory-named.jar", build / "classes/cn/zzydd/ricktechnology/addon/upgrade/ModuleClock.class", build / "classes/cn/zzydd/ricktechnology/addon/upgrade/RefillSchedule.class"]:
            fingerprint[str(path)] = hashlib.sha256(path.read_bytes()).hexdigest()
    (destination / "inputs-sha256.json").write_text(json.dumps(fingerprint, indent=2), encoding="utf-8")
    records = []
    for batch in range(1, args.rounds + 1):
        order = versions if batch % 2 else list(reversed(versions))
        for version in order:
            run = destination / f"batch-{batch}-{version}"
            options = ["-ea", "-Xms256m", "-Xmx256m", "-cp", str(classes) + os.pathsep + classpath(PROJECTS[version]), PACKAGE, version, args.scale]
            print(f"Running batch {batch}/{args.rounds} {version}", flush=True)
            result = java(options, run.with_suffix(".args"), PROJECTS[version])
            run.with_suffix(".log").write_text(result.stdout, encoding="utf-8")
            if result.returncode:
                raise SystemExit(result.stdout)
            for line in result.stdout.splitlines():
                if not line.startswith("BENCH,"):
                    continue
                _, version_name, scenario, guns, ticks, elapsed, per_tick, per_gun, observed = line.split(",")
                records.append(dict(batch=batch, version=version_name, scenario=scenario, guns=int(guns), ticks=int(ticks), cpu_ns=int(elapsed), ns_per_tick=float(per_tick), ns_per_gun_tick=float(per_gun), observed=int(observed)))
            if len([row for row in records if row["batch"] == batch and row["version"] == version]) != 9:
                raise SystemExit("Benchmark did not emit all nine scenarios: " + str(run))
    with (destination / "results.csv").open("w", newline="", encoding="utf-8") as output:
        writer = csv.DictWriter(output, fieldnames=records[0].keys())
        writer.writeheader()
        writer.writerows(records)
    summary = [
        "Environment: "+platform.platform()+"; CPU="+platform.processor()+"; logical cores="+str(os.cpu_count()),
        "Calling-thread CPU microbenchmark; real transformed Inventory/ItemStack/PortalGunData overlay, fixture server/player, no running world/FML/network/client.",
        "Same source compiled once against baseline and loaded against each release. 1/37/370 guns on 1/1/10 players; fixed amount zero, midpoint random event; genuine zero-refill attempts.",
        "Fixed-stable: both versions fixed 10 minutes. Dynamic-stable: old fixed10 vs new1..10 square at 100%, same event frequency. Both use native Inventory.tick then ModuleClock.serverTick.",
        "Changes every 200 ticks on 37 guns. Fixed change: 75<->150 and fixed10 both. Same bucket: 75<->76 of capacity150 remains50%; new period3.25 vs old10. Cross bucket:75<->150 gives50<->100%, new3.25<->10 vs old10. New dynamic cases perform requested additional scheduling; not equivalent workload semantics.",
        f"{args.rounds} alternating release-order batches, fixed workloads per scenario, warmup is half measured ticks, debug false, current-thread CPU excludes GC/compiler threads; no timing threshold or whole-game performance claim.",
        "Windows calling-thread CPU has finite accounting granularity; small percentage differences may be noise. Full raw measurements follow in results.csv.",
        "scenario,guns,baseline_median_ns_per_tick,current_median_ns_per_tick,current_over_baseline,baseline_range,current_range",
    ]
    for scenario, guns in dict.fromkeys((row["scenario"], row["guns"]) for row in records):
        grouped = {version: [row["ns_per_tick"] for row in records if row["version"] == version and row["scenario"] == scenario and row["guns"] == guns] for version in versions}
        if len(versions) == 2:
            old, new = grouped["baseline142"], grouped["current143"]
            summary.append(f"{scenario},{guns},{statistics.median(old):.3f},{statistics.median(new):.3f},{statistics.median(new)/statistics.median(old):.4f},{min(old):.3f}..{max(old):.3f},{min(new):.3f}..{max(new):.3f}")
        else:
            values = grouped[versions[0]]
            summary.append(f"{scenario},{guns},{versions[0]},median={statistics.median(values):.3f},range={min(values):.3f}..{max(values):.3f}")
    (destination / "summary.txt").write_text("\n".join(summary) + "\n", encoding="utf-8")
    print("\n".join(summary), flush=True)


if __name__ == "__main__":
    main()
