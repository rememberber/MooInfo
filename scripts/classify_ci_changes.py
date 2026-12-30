#!/usr/bin/env python3
"""Skip expensive native CI only for a known, explicit docs-only diff."""
import json
import os
import re
import subprocess
from pathlib import Path

DOC_FILES = {"README.md", "README.zh-CN.md", "RESTART_UPDATE.md", "_config.yml",
             "download_links.json", "scripts/RELEASE-EVIDENCE.md"}


def docs_only(paths):
    return bool(paths) and all(p in DOC_FILES or p.startswith("screenshot/") for p in paths)


def validate_download_links(path):
    links = json.loads(path.read_text(encoding="utf-8"))
    suffixes = {"windows": "windows-x64.exe", "macSilicon": "mac-apple-silicon.dmg",
                "mac": "mac-intel.dmg", "linux": "linux-x64.deb"}
    if set(links) != set(suffixes):
        raise ValueError("Missing/unexpected download link platform")
    versions = set()
    for key, suffix in suffixes.items():
        match = re.fullmatch(r"https://github\.com/rememberber/MooInfo/releases/download/v"
                             r"([0-9]+\.[0-9]+\.[0-9]+)/MooInfo-\1-" + re.escape(suffix), links[key])
        if not match:
            raise ValueError("Invalid or inconsistent installer link for " + key)
        versions.add(match.group(1))
    if len(versions) != 1:
        raise ValueError("Download links must use one exact release version")


def changed_paths(base, head):
    if not all(re.fullmatch(r"[0-9a-f]{40}", v or "") and v != "0"*40 for v in (base, head,)):
        return None
    result = subprocess.run(["git", "diff", "--name-only", "--no-renames", "-z", base, head, "--"],
                            capture_output=True, check=False)
    if result.returncode:
        return None
    return [os.fsdecode(p) for p in result.stdout.split(b"\0") if p]


def main():
    event = json.loads(Path(os.environ["GITHUB_EVENT_PATH"]).read_text(encoding="utf-8"))
    kind = os.environ["GITHUB_EVENT_NAME"]
    head = os.environ["GITHUB_SHA"]
    base = event.get("before") if kind == "push" else event.get("pull_request", {}).get("base", {}).get("sha") if kind == "pull_request" else None
    paths = changed_paths(base, head)
    skip = docs_only(paths)
    if skip:
        validate_download_links(Path("download_links.json"))
    with Path(os.environ["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as file:
        file.write(f"docs_only={str(skip).lower()}\n")
    print("Known docs-only changes: native/test CI skipped" if skip else "Code, mixed, manual or unknown diff: full CI")


if __name__ == "__main__":
    main()
