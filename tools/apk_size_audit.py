#!/usr/bin/env python3
"""Read-only APK ZIP inventory. No install, execution, extraction or network access."""
import argparse
import hashlib
import json
import re
from collections import defaultdict
from pathlib import Path
from zipfile import ZipFile


FFMPEG_LIBS = {
    "libavcodec.so", "libavdevice.so", "libavfilter.so", "libavformat.so",
    "libavutil.so", "libffmpegkit.so", "libffmpegkit_abidetect.so",
    "libswresample.so", "libswscale.so",
}


def summarize(infos):
    return {
        "entries": len(infos),
        "compressed_bytes": sum(i.compress_size for i in infos),
        "uncompressed_bytes": sum(i.file_size for i in infos),
    }


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def group(name):
    if re.fullmatch(r"classes\d*\.dex", name):
        return "dex"
    if name == "resources.arsc":
        return "resource_table"
    return name.split("/", 1)[0] if "/" in name else "other_root"


def inspect(apk, top=20):
    apk = Path(apk)
    groups = defaultdict(list)
    native = defaultdict(list)
    stored_native = []
    ffmpeg = []
    with ZipFile(apk) as z:
        infos = [i for i in z.infolist() if not i.is_dir()]
        for i in infos:
            groups[group(i.filename)].append(i)
            fields = i.filename.split("/")
            if len(fields) == 3 and fields[0] == "lib" and fields[-1].endswith(".so"):
                native[fields[1]].append(i)
                if i.compress_type == 0:
                    stored_native.append(i)
                if fields[-1] in FFMPEG_LIBS:
                    ffmpeg.append(i)
        payload = summarize(infos)
        report = {
            "apk_bytes": apk.stat().st_size,
            "sha256": sha256(apk),
            "zip_payload": payload,
            "zip_overhead_bytes": apk.stat().st_size - payload["compressed_bytes"],
            "archive_groups": {k: summarize(v) for k, v in sorted(groups.items())},
            "native_abis": {k: summarize(v) for k, v in sorted(native.items())},
            "native_uncompressed_entries": summarize(stored_native),
            "ffmpeg_named_native_entries": summarize(ffmpeg),
            "largest_entries": [
                {"path": i.filename, **summarize([i]), "zip_method": i.compress_type}
                for i in sorted(infos, key=lambda i: (-i.compress_size, i.filename))[:top]
            ],
        }
    return report


def compare(before, after):
    groups = before["archive_groups"].keys() | after["archive_groups"].keys()
    return {
        "apk_bytes_delta": after["apk_bytes"] - before["apk_bytes"],
        "compressed_bytes_delta_by_group": {
            k: after["archive_groups"].get(k, {}).get("compressed_bytes", 0)
            - before["archive_groups"].get(k, {}).get("compressed_bytes", 0)
            for k in sorted(groups)
        },
    }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("apk", type=Path)
    p.add_argument("--baseline", type=Path)
    p.add_argument("--top", type=int, default=20)
    args = p.parse_args()
    if args.top < 0:
        p.error("--top must be non-negative")
    report = inspect(args.apk, args.top)
    if args.baseline:
        baseline = inspect(args.baseline, args.top)
        report["baseline_sha256"] = baseline["sha256"]
        report["comparison"] = compare(baseline, report)
    print(json.dumps(report, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
