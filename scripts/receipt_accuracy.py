#!/usr/bin/env python3
"""Measure how well merchant, date and total are read from real receipts.

    git clone --depth 1 https://github.com/zzzDavid/ICDAR-2019-SROIE
    python3 scripts/receipt_accuracy.py ICDAR-2019-SROIE/data

Needs a running emulator or a phone with USB debugging, and takes about six minutes on a phone. The 626 scanned receipts are the training part of SROIE (ICDAR 2019).
Shops are split into a tuning and a test set, so the parser was never tuned on a test shop.
"""

import collections
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP = "com.spendsnap.debug"
FOLDER = f"/sdcard/Android/data/{APP}/files"


def run(*command: str, **options) -> str:
    return subprocess.run(command, check=True, text=True, stdout=subprocess.PIPE, cwd=ROOT, **options).stdout


def shop(name: str) -> str:
    return re.sub("[^A-Z0-9]", "", name.upper())[:8]


def recognise(images: Path, out: Path) -> None:
    """Run ML Kit on the phone or emulator over every photo."""
    run("./gradlew", "-q", ":app:installDebug", ":app:installDebugAndroidTest")
    run("adb", "shell", f"mkdir -p {FOLDER}/receipts")
    run("adb", "push", f"{images}/.", f"{FOLDER}/receipts/")
    if run("adb", "shell", "getprop", "ro.kernel.qemu").strip() == "1":
        run("adb", "root")
        run("adb", "wait-for-device")
        user = run("adb", "shell", "stat", "-c", "%u", f"/data/data/{APP}").strip()
        run("adb", "shell", f"chown -R {user}:ext_data_rw {FOLDER}")
    runner = f"{APP}.test/com.spendsnap.HiltTestRunner"
    run("adb", "shell", "am", "instrument", "-w", "-e", "class", "com.spendsnap.ReceiptTextDump", runner)
    run("adb", "pull", f"{FOLDER}/receipt-text.jsonl", str(out))


def score(rows: list[dict], path: Path) -> dict:
    path.write_text("".join(json.dumps(row) + "\n" for row in rows))
    test = ["./gradlew", "-q", ":app:testDebugUnitTest", "--tests", "*ReceiptAccuracy", "--rerun"]
    run(*test, env={**os.environ, "RECEIPTS": str(path)})
    counts: dict = collections.defaultdict(collections.Counter)
    for line in Path(f"{path}.tsv").read_text().splitlines()[1:]:
        _, field, result, *_ = line.split("\t")
        counts[field][result] += 1
    return {"receipts": len(rows), "shops": len({shop(r["merchant"]) for r in rows}), "fields": counts}


def main() -> None:
    data = Path(sys.argv[1]).resolve()
    with tempfile.TemporaryDirectory() as folder:
        text = Path(folder) / "text.jsonl"
        recognise(data / "img", text)
        sets: dict = {"tuning": [], "test": []}
        for line in text.read_text().splitlines():
            row = json.loads(line)
            label = json.loads((data / "key" / f"{row['id']}.json").read_text())
            row |= {"merchant": label.get("company", ""), "date": label.get("date", ""), "total": label.get("total", "")}
            tuning = int(hashlib.md5(shop(row["merchant"]).encode()).hexdigest(), 16) % 3 == 0
            sets["tuning" if tuning else "test"].append(row)
        millis = sorted(row["millis"] for rows in sets.values() for row in rows)
        result = {name: score(rows, Path(folder) / f"{name}.jsonl") for name, rows in sets.items()}
    result["device"] = " ".join(run("adb", "shell", "getprop", "ro.product.model").split())
    result["recognitionMillis"] = {"p50": millis[len(millis) // 2], "p95": millis[len(millis) * 95 // 100]}
    out = ROOT / "results" / "receipts.json"
    out.write_text(json.dumps(result, indent=2) + "\n")
    print(out.read_text())


if __name__ == "__main__":
    main()
