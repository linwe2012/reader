#!/usr/bin/env python3
"""Profile cold launch timing and frame stats of com.linleon.reader via ADB.

Usage:
    python3 scripts/profile_cold_launch.py [--serial SERIAL] [--runs N] [--pkg PKG] [--wake]
"""

import argparse
import os
import re
import subprocess
import time
from pathlib import Path


def resolve_device_alias(name: str) -> str:
    """Resolve a device alias from .dev-executor.toml [devices] if present."""
    cfg_path = Path(__file__).resolve().parent.parent / ".dev-executor.toml"
    if not cfg_path.is_file():
        return name
    in_devices = False
    for raw in cfg_path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("[") and line.endswith("]"):
            in_devices = line == "[devices]"
            continue
        if in_devices and "=" in line:
            k, v = line.split("=", 1)
            if k.strip() == name:
                return v.strip().strip('"').strip("'")
    return name


def resolve_serial(requested: str | None) -> str:
    candidate = requested or os.environ.get("ANDROID_SERIAL") or os.environ.get("DEV_EXECUTOR_DEVICE")
    if candidate:
        return resolve_device_alias(candidate)
    out = subprocess.run(["adb", "devices", "-l"], capture_output=True, text=True).stdout
    for line in out.splitlines()[1:]:
        parts = line.split()
        if len(parts) >= 2 and parts[1] == "device":
            return parts[0]
    raise RuntimeError(f"No online adb device found:\n{out}")


def adb(serial: str, *args: str) -> str:
    res = subprocess.run(["adb", "-s", serial, *args], capture_output=True, text=True)
    return res.stdout


def percentile(values: list[float], p: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    idx = (len(ordered) - 1) * (p / 100.0)
    lo = int(idx)
    hi = min(lo + 1, len(ordered) - 1)
    return ordered[lo] + (ordered[hi] - ordered[lo]) * (idx - lo)


def parse_framestats(gfx_out: str) -> tuple[list[str], dict[str, tuple[int, float, float, float, float]]]:
    summary: list[str] = []
    for line in gfx_out.splitlines():
        stripped = line.strip()
        if any(
            k in stripped
            for k in (
                "Total frames rendered:",
                "Janky frames:",
                "50th percentile:",
                "90th percentile:",
                "95th percentile:",
                "99th percentile:",
            )
        ):
            summary.append(stripped)

    lines = gfx_out.splitlines()
    header_idx = next((i for i, l in enumerate(lines) if l.startswith("Flags,")), None)
    stages: dict[str, tuple[int, float, float, float, float]] = {}
    if header_idx is None:
        return summary, stages

    cols = [c.strip() for c in lines[header_idx].split(",")]
    idx = {name: i for i, name in enumerate(cols)}
    rows: list[list[int]] = []
    for line in lines[header_idx + 1 :]:
        if line.startswith("---PROFILEDATA---") or not line.strip():
            break
        parts = line.split(",")
        if len(parts) < len(cols):
            continue
        try:
            if int(parts[idx["Flags"]]) != 0:
                continue
            rows.append([int(x) if x.strip().lstrip("-").isdigit() else 0 for x in parts[: len(cols)]])
        except (KeyError, ValueError):
            continue

    def span_ms(start_col: str, end_col: str) -> list[float]:
        if start_col not in idx or end_col not in idx:
            return []
        s_i, e_i = idx[start_col], idx[end_col]
        vals = []
        for r in rows:
            s, e = r[s_i], r[e_i]
            if 0 < s <= e:
                vals.append((e - s) / 1_000_000.0)
        return vals

    for label, start_col, end_col in (
        ("UI+Sync (Intended->IssueDraw)", "IntendedVsync", "IssueDrawCommandsStart"),
        ("IssueDraw (IssueDraw->Swap)", "IssueDrawCommandsStart", "SwapBuffers"),
        ("GPU (Swap->GpuComplete)", "SwapBuffers", "GpuCompleted"),
        ("Total (Intended->GpuComplete)", "IntendedVsync", "GpuCompleted"),
    ):
        vals = span_ms(start_col, end_col)
        if vals:
            stages[label] = (
                len(vals),
                round(percentile(vals, 50), 2),
                round(percentile(vals, 90), 2),
                round(percentile(vals, 99), 2),
                round(max(vals), 2),
            )
    return summary, stages


def run_cold_launch(serial: str, pkg: str, run_idx: int, settle_sec: float) -> None:
    activity = f"{pkg}/.MainActivity"
    adb(serial, "shell", "am", "force-stop", pkg)
    time.sleep(0.8)
    adb(serial, "logcat", "-c")
    adb(serial, "shell", "dumpsys", "gfxinfo", pkg, "reset")
    t0 = time.monotonic()
    start_out = adb(serial, "shell", "am", "start", "-W", "-n", activity)
    wall_ms = (time.monotonic() - t0) * 1000.0

    time.sleep(settle_sec)
    logs = adb(
        serial,
        "logcat",
        "-d",
        "-v",
        "epoch",
        "-s",
        "ColdLaunchPerf:I",
        "ActivityTaskManager:I",
        "Choreographer:I",
        "NativeBookIr:I",
        "ReaderVM:I",
    )
    gfx = adb(serial, "shell", "dumpsys", "gfxinfo", pkg, "framestats")
    summary, stages = parse_framestats(gfx)

    total_time = None
    wait_time = None
    for line in start_out.splitlines():
        m = re.match(r"TotalTime:\s*(\d+)", line.strip())
        if m:
            total_time = int(m.group(1))
        m2 = re.match(r"WaitTime:\s*(\d+)", line.strip())
        if m2:
            wait_time = int(m2.group(1))

    perf_lines = [l.strip() for l in logs.splitlines() if "ColdLaunchPerf" in l]
    atm_lines = [l.strip() for l in logs.splitlines() if f"Displayed {pkg}" in l]
    choreo_lines = [l.strip() for l in logs.splitlines() if "Skipped " in l and "frames" in l]

    print(f"\n=== COLD LAUNCH RUN {run_idx} ({pkg}) ===")
    print(f"  am start -W: TotalTime={total_time}ms WaitTime={wait_time}ms wall={wall_ms:.0f}ms")
    for line in atm_lines:
        print(f"  ATM: {line}")
    for line in choreo_lines[:6]:
        print(f"  Choreographer: {line}")
    for line in dict.fromkeys(summary):
        print(f"  gfxinfo: {line}")
    for label, (n, p50, p90, p99, mx) in stages.items():
        print(f"  {label:32s}: n={n:3d} p50={p50:6.2f} p90={p90:6.2f} p99={p99:6.2f} max={mx:6.2f}")
    if perf_lines:
        print("  ColdLaunchPerf stages:")
        for line in perf_lines:
            print(f"    {line}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Profile cold launch timing and framestats via ADB.")
    parser.add_argument("--serial", help="ADB serial or .dev-executor.toml [devices] alias")
    parser.add_argument("--pkg", default="com.linleon.reader", help="Package name (default: com.linleon.reader)")
    parser.add_argument("--runs", type=int, default=2, help="Number of cold-launch iterations (default: 2)")
    parser.add_argument("--settle", type=float, default=3.5, help="Seconds to wait after am start -W (default: 3.5)")
    parser.add_argument("--wake", action="store_true", help="Send KEYCODE_WAKEUP before profiling")
    args = parser.parse_args()

    serial = resolve_serial(args.serial)
    print(f"Using device: {serial}")
    if args.wake:
        adb(serial, "shell", "input", "keyevent", "KEYCODE_WAKEUP")
        time.sleep(0.3)
    for i in range(1, max(1, args.runs) + 1):
        run_cold_launch(serial, args.pkg, i, args.settle)


if __name__ == "__main__":
    main()
