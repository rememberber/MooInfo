#!/usr/bin/env python3
"""Bind native packaging results to the exact CI source and verify release bytes."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess

PLATFORMS = {"mac-apple-silicon": ".dmg", "mac-intel": ".dmg",
             "windows-x64": ".exe", "linux-x64": ".deb"}
REPOSITORY = "rememberber/MooInfo"
MANIFEST = "candidate-evidence.json"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def identity(tag):
    require(re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", tag), "Invalid release tag")
    result = {"product": "MooInfo Classic", "repository": os.environ["GITHUB_REPOSITORY"],
              "tag": tag, "version": tag[1:], "commit": os.environ["GITHUB_SHA"],
              "run_id": os.environ["GITHUB_RUN_ID"], "run_attempt": os.environ["GITHUB_RUN_ATTEMPT"]}
    require(result["repository"] == REPOSITORY, "Unexpected repository")
    require(re.fullmatch(r"[0-9a-f]{40}", result["commit"]), "Invalid commit")
    require(all(result[k].isdigit() for k in ("run_id", "run_attempt")), "Invalid run identity")
    return result


def hash_file(path):
    require(path.is_file() and not path.is_symlink(), f"Not a regular asset: {path}")
    sha256, sha512, size = hashlib.sha256(), hashlib.sha512(), 0
    with path.open("rb") as file:
        while chunk := file.read(1024 * 1024):
            sha256.update(chunk)
            sha512.update(chunk)
            size += len(chunk)
    require(size > 0, f"Empty asset: {path}")
    return {"name": path.name, "size": size, "sha256": sha256.hexdigest(), "sha512": sha512.hexdigest()}


def write(path, data):
    path.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def files(directory):
    require(directory.is_dir(), f"Missing directory: {directory}")
    result = sorted(directory.iterdir())
    require(all(p.is_file() and not p.is_symlink() for p in result), f"Unexpected nested/symlink asset: {directory}")
    return result


def required_names(version, platform):
    return {f"MooInfo-{version}-{platform}{PLATFORMS[platform]}",
            f"MooInfo-{version}-restart-update-{platform}.zip"}


def candidate(directory, tag, platform):
    source = identity(tag)
    assets = [hash_file(p) for p in files(directory)]
    names = {a["name"] for a in assets}
    require(required_names(source["version"], platform) <= names, "Incomplete platform assets")
    require(all(n.startswith(f"MooInfo-{source['version']}-{platform}") or
                n == f"MooInfo-{source['version']}-restart-update-{platform}.zip" for n in names),
            "Unexpected product/platform name")
    report = dict(source, platform=platform, verification="native-package-and-updater-verified", assets=assets)
    output = directory / MANIFEST
    require(not output.exists(), "Candidate evidence already exists")
    write(output, report)
    with Path(os.environ["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as f:
        f.write(f"evidence_sha256={hash_file(output)['sha256']}\n")


def assemble(directory, output, tag, api_metadata, expected_json, report_path):
    source = identity(tag)
    expected = json.loads(expected_json)
    require(set(expected) == set(PLATFORMS), "Unexpected candidate platforms")
    api = read(api_metadata)["artifacts"]
    output.mkdir()
    candidates = []
    all_names = set()
    for platform, binding in expected.items():
        aid, digest, evidence_sha = binding
        require(aid.isdigit() and re.fullmatch(r"[0-9a-f]{64}", evidence_sha), "Missing job artifact/evidence identity")
        require(re.fullmatch(r"sha256:[0-9a-f]{64}", digest), "Missing artifact digest")
        matches = [a for a in api if str(a["id"]) == aid]
        require(len(matches) == 1, f"Missing unique run artifact: {platform}")
        a = matches[0]
        require(a["name"] == platform and not a["expired"] and a["digest"] == digest, "Run artifact metadata mismatch")
        require(a["workflow_run"]["head_sha"] == source["commit"] and
                str(a["workflow_run"]["id"]) == source["run_id"], "Wrong artifact source")
        native_dir = directory / platform
        evidence = native_dir / MANIFEST
        require(hash_file(evidence)["sha256"] == evidence_sha, "Candidate evidence digest mismatch")
        sealed = read(evidence)
        require(all(sealed.get(k) == v for k, v in source.items()), "Wrong candidate identity or attempt")
        require(sealed["platform"] == platform and sealed["verification"] == "native-package-and-updater-verified",
                "Wrong candidate verification status")
        actual = [hash_file(p) for p in files(native_dir) if p.name != MANIFEST]
        require(actual == sealed["assets"], "Candidate payload SHA-256/SHA-512 mismatch")
        require(required_names(source["version"], platform) <= {r["name"] for r in actual}, "Missing installer or OTA")
        for record in actual:
            name = record["name"]
            require(name not in all_names, "Duplicate asset across platforms")
            all_names.add(name)
            if not name.endswith(".jar"):
                # Both directories are inside the same CI workspace. Rename the
                # already-verified payload, rather than duplicating ~800 MB of
                # reads/writes. The final signed publication rehashes every file.
                os.replace(native_dir / name, output / name)
        candidates.append({"platform": platform, "artifact_id": aid, "artifact_digest": digest,
                           "evidence_sha256": evidence_sha, "verification": sealed["verification"], "assets": actual})
    write(report_path, dict(source, candidates=candidates))


def verify_published(directory, report_path, metadata, output):
    report = read(report_path)
    require(all(report.get(k) == v for k, v in identity(report["tag"]).items()), "Wrong release source")
    paths = files(directory)
    actual = {p.name: hash_file(p) for p in paths}
    expected = {a["name"]: a for c in report["candidates"] for a in c["assets"] if not a["name"].endswith(".jar")}
    require(set(actual) == set(expected) | {"restart-update-manifest.txt", "restart-update-manifest.txt.sig"},
            "Unexpected signed release payload")
    require(all(actual[n] == r for n, r in expected.items()), "Signed payload differs from native candidate")
    body = ["repository=" + REPOSITORY, "tag=" + report["tag"], "commit=" + report["commit"],
            "keyId=mooinfo-java-ota-v1"]
    for p in PLATFORMS:
        a = actual[f"MooInfo-{report['version']}-restart-update-{p}.zip"]
        body.append(f"{p}\t{a['name']}\t{a['size']}\t{a['sha256']}")
    require((directory / "restart-update-manifest.txt").read_bytes() == ("\n".join(body) + "\n").encode("ascii"),
            "OTA manifest identity or payload digest differs")
    subprocess.run(["node", str(Path(__file__).with_name("verify_restart_update.mjs")), str(directory)], check=True)
    published = read(metadata)["assets"]
    require(len(published) == len(actual) and {a["name"] for a in published} == set(actual), "Incomplete or duplicate published assets")
    for a in published:
        name = a["name"]
        require(a.get("id") and a["size"] == actual[name]["size"] and a.get("digest") == "sha256:" + actual[name]["sha256"],
                f"Published asset metadata mismatch: {name}")
        actual[name]["release_asset_id"] = a["id"]
        actual[name]["github_digest"] = a["digest"]
    report["release_verification"] = {"candidate_sha256_sha512": True, "ota_manifest_identity": True,
                                      "ota_ed25519_pinned_key": True, "github_asset_sha256_size": True}
    report["release_assets"] = list(actual.values())
    write(output, report)
    print(f"Verified {len(actual)} release assets on CI by name, size, SHA-256/SHA-512, and signed OTA identity")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    c = sub.add_parser("candidate")
    c.add_argument("directory", type=Path); c.add_argument("tag"); c.add_argument("platform", choices=PLATFORMS)
    a = sub.add_parser("assemble")
    a.add_argument("directory", type=Path); a.add_argument("output", type=Path); a.add_argument("tag")
    a.add_argument("api_metadata", type=Path); a.add_argument("expected_json"); a.add_argument("report_path", type=Path)
    v = sub.add_parser("verify-published")
    v.add_argument("directory", type=Path); v.add_argument("report_path", type=Path)
    v.add_argument("metadata", type=Path); v.add_argument("output", type=Path)
    args = vars(parser.parse_args())
    command = args.pop("command")
    {"candidate": candidate, "assemble": assemble, "verify-published": verify_published}[command](**args)


if __name__ == "__main__":
    main()
