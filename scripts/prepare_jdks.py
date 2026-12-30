#!/usr/bin/env python3
"""Download and normalize packaged JDKs into the repository-local jdks/ cache."""

from __future__ import annotations

import argparse
import json
import http.client
import hashlib
import os
import re
import urllib.parse
import shutil
import sys
import tarfile
import tempfile
import time
import urllib.request
import zipfile
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable


@dataclass(frozen=True)
class TargetSpec:
    key: str
    platform_dir: str
    arch_dir: str
    adoptium_os: str
    adoptium_arch: str
    archive_type: str

    @property
    def archive_suffix(self) -> str:
        return "zip" if self.archive_type == "zip" else "tar.gz"


TARGETS = {
    "mac-x64": TargetSpec("mac-x64", "mac", "x64", "mac", "x64", "tar.gz"),
    "mac-arm64": TargetSpec("mac-arm64", "mac", "arm64", "mac", "aarch64", "tar.gz"),
    "windows-x64": TargetSpec("windows-x64", "windows", "x64", "windows", "x64", "zip"),
    "linux-x64": TargetSpec("linux-x64", "linux", "x64", "linux", "x64", "tar.gz"),
}


def log(message: str) -> None:
    print(message, flush=True)


def format_size(num_bytes: int) -> str:
    value = float(num_bytes)
    for unit in ("B", "KiB", "MiB", "GiB", "TiB"):
        if value < 1024 or unit == "TiB":
            if unit == "B":
                return f"{int(value)} {unit}"
            return f"{value:.1f} {unit}"
        value /= 1024


def build_download_url(version: str, spec: TargetSpec) -> str:
    return (
        f"https://api.adoptium.net/v3/binary/latest/{version}/ga/"
        f"{spec.adoptium_os}/{spec.adoptium_arch}/jdk/hotspot/normal/eclipse"
    )


def build_jmods_download_url(version: str, spec: TargetSpec) -> str:
    # Temurin 24+ omits jmods from the JDK archive (JEP 493). JavaPackager still
    # needs that directory to create a customized runtime.
    return (
        f"https://api.adoptium.net/v3/binary/latest/{version}/ga/"
        f"{spec.adoptium_os}/{spec.adoptium_arch}/jmods/hotspot/normal/eclipse?project=jdk"
    )


def java_binary_candidates(home_dir: Path) -> list[Path]:
    return [home_dir / "bin" / "java", home_dir / "bin" / "java.exe"]


def has_java_binary(home_dir: Path) -> bool:
    return any(candidate.exists() for candidate in java_binary_candidates(home_dir))


def has_jmods(home_dir: Path) -> bool:
    jmods_dir = home_dir / "jmods"
    return jmods_dir.is_dir() and any(jmods_dir.glob("*.jmod"))


def parse_targets(raw_targets: str) -> list[TargetSpec]:
    requested = [item.strip() for item in raw_targets.split(",") if item.strip()]
    if not requested:
        raise ValueError("No targets were provided.")
    if requested == ["all"]:
        return list(TARGETS.values())

    unknown = [item for item in requested if item not in TARGETS]
    if unknown:
        supported = ", ".join(sorted(TARGETS))
        raise ValueError(f"Unsupported targets: {', '.join(unknown)}. Supported: {supported}")

    return [TARGETS[item] for item in requested]


def safe_extract_tar(archive_path: Path, destination: Path) -> None:
    with tarfile.open(archive_path, "r:gz") as archive:
        for member in archive.getmembers():
            member_path = destination / member.name
            resolved = member_path.resolve()
            if not resolved.is_relative_to(destination.resolve()):
                raise RuntimeError(f"Refusing to extract unsafe archive entry: {member.name}")
            if member.issym() or member.islnk():
                linked = (member_path.parent if member.issym() else destination) / member.linkname
                if not linked.resolve().is_relative_to(destination.resolve()):
                    raise RuntimeError("Refusing to extract external archive link")
            if member.ischr() or member.isblk() or member.isfifo():
                raise RuntimeError("Refusing to extract special archive entry")
        if hasattr(tarfile, "data_filter"):
            archive.extractall(destination, filter="data")
        else:
            archive.extractall(destination)


def safe_extract_zip(archive_path: Path, destination: Path) -> None:
    with zipfile.ZipFile(archive_path) as archive:
        for member in archive.infolist():
            member_path = destination / member.filename
            resolved = member_path.resolve()
            if not resolved.is_relative_to(destination.resolve()):
                raise RuntimeError(f"Refusing to extract unsafe archive entry: {member.filename}")
        archive.extractall(destination)


def download_file(url: str, destination: Path) -> None:
    """Publish only a complete archive into the shared cache, with bounded retries."""
    destination.parent.mkdir(parents=True, exist_ok=True)
    partial = destination.with_name(destination.name + ".partial")
    request = urllib.request.Request(
        url,
        headers={"User-Agent": "MooInfo-JDK-Prep/1.2", "Accept": "application/octet-stream"},
    )
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=45) as response, partial.open("wb") as output:
                length = response.headers.get("Content-Length")
                total_size = int(length) if length and length.isdigit() else None
                bytes_written = 0
                last_reported = 0
                log("    download size: " + (format_size(total_size) if total_size else "unknown"))
                while True:
                    chunk = response.read(1024 * 1024)
                    if not chunk:
                        break
                    output.write(chunk)
                    bytes_written += len(chunk)
                    if total_size is not None and bytes_written > total_size:
                        raise OSError("Download exceeded Content-Length")
                    if bytes_written - last_reported >= 10 * 1024 * 1024:
                        log("    downloading: " + format_size(bytes_written))
                        last_reported = bytes_written
                if bytes_written <= 0 or (total_size is not None and bytes_written != total_size):
                    raise OSError("Incomplete JDK download")
            partial.replace(destination)
            log("    downloaded : " + format_size(bytes_written))
            return
        except (OSError, RuntimeError, http.client.HTTPException):
            partial.unlink(missing_ok=True)
            if attempt == 2:
                raise
            log("    transient download failure; retrying")
            time.sleep(2 ** attempt)


def locate_java_home(root: Path) -> Path:
    candidates: list[Path] = []
    for pattern in ("java", "java.exe"):
        for binary in root.rglob(pattern):
            if binary.parent.name != "bin":
                continue
            candidates.append(binary.parent.parent)

    if not candidates:
        raise RuntimeError(f"Could not locate a Java home under {root}")

    return sorted(candidates, key=lambda item: (len(item.relative_to(root).parts), str(item)))[0]


def locate_jmods_dir(root: Path) -> Path:
    # Temurin JDK archives nest modules in Contents/Home/jmods. The separate
    # jmods download uses a versioned folder such as jdk-25.0.4.1+1-jmods.
    search_roots = [root]
    if root.exists():
        search_roots.extend(path for path in root.rglob("*") if path.is_dir())
    candidates = [directory for directory in search_roots if any(directory.glob("*.jmod"))]
    if not candidates:
        preview = ""
        if root.exists():
            preview = ", ".join(sorted(path.name for path in root.iterdir())[:8])
        detail = f" (found: {preview})" if preview else ""
        raise RuntimeError(f"Could not locate jmods under {root}{detail}")

    return sorted(candidates, key=lambda item: (len(item.relative_to(root).parts), str(item)))[0]


def install_jmods(install_home: Path, jmods_dir: Path) -> None:
    if not any(jmods_dir.glob("*.jmod")):
        raise RuntimeError(f"jmods directory has no modules: {jmods_dir}")

    destination = install_home / "jmods"
    if destination.exists():
        shutil.rmtree(destination)
    shutil.copytree(jmods_dir, destination, symlinks=True)


def write_metadata(destination: Path, spec: TargetSpec, version: str, source_url: str) -> None:
    metadata = {
        "target": spec.key,
        "platform": spec.platform_dir,
        "arch": spec.arch_dir,
        "jdkVersion": version,
        "vendor": "Eclipse Temurin",
        "source": source_url,
    }
    (destination / ".mooinfo-jdk.json").write_text(
        json.dumps(metadata, indent=2, ensure_ascii=False) + "\n",
        encoding="utf-8",
    )


def install_from_existing_java_home(install_home: Path, java_home: Path) -> None:
    if not has_java_binary(java_home):
        raise RuntimeError(f"Provided java home is missing java executable: {java_home}")

    install_home.parent.mkdir(parents=True, exist_ok=True)
    if install_home.exists():
        shutil.rmtree(install_home)
    shutil.copytree(java_home, install_home, symlinks=True)


def prepare_target(
    project_root: Path,
    version: str,
    spec: TargetSpec,
    force: bool,
    resolve_only: bool,
    java_home_override: Path | None,
) -> Path:
    source_url = build_download_url(version, spec)
    jmods_url = build_jmods_download_url(version, spec)
    downloads_dir = project_root / "downloads" / "jdks"
    archive_path = downloads_dir / f"temurin-{version}-{spec.key}.{spec.archive_suffix}"
    jmods_archive_path = downloads_dir / f"temurin-{version}-{spec.key}-jmods.{spec.archive_suffix}"
    install_home = project_root / "jdks" / spec.platform_dir / spec.arch_dir / "home"
    log(f"==> {spec.key}")
    log(f"    source: {source_url}")
    log(f"    jmods : {jmods_url}")
    log(f"    cache : {archive_path}")
    log(f"    home  : {install_home}")

    if resolve_only:
        return install_home

    if force:
        if archive_path.exists():
            archive_path.unlink()
        if jmods_archive_path.exists():
            jmods_archive_path.unlink()
        if install_home.exists():
            shutil.rmtree(install_home)

    if has_java_binary(install_home):
        log(f"    reuse : {install_home}")
    elif java_home_override is not None:
        log(f"    reuse JAVA_HOME -> {java_home_override}")
        install_from_existing_java_home(install_home, java_home_override)
        write_metadata(install_home, spec, version, f"java-home:{java_home_override}")
    else:
        if not archive_path.is_file() or archive_path.stat().st_size == 0:
            log(f"    download -> {archive_path.name}")
            download_file(source_url, archive_path)
        else:
            log(f"    archive reuse -> {archive_path.name}")

        with tempfile.TemporaryDirectory(prefix=f"mooinfo-{spec.key}-") as tmp_dir:
            extract_root = Path(tmp_dir) / "extract"
            extract_root.mkdir(parents=True, exist_ok=True)
            log(f"    extract -> {archive_path.name}")
            if spec.archive_type == "zip":
                safe_extract_zip(archive_path, extract_root)
            else:
                safe_extract_tar(archive_path, extract_root)

            discovered_home = locate_java_home(extract_root)
            staged_home = Path(tmp_dir) / "home"
            log(f"    stage  -> {discovered_home}")
            shutil.move(str(discovered_home), staged_home)

            install_home.parent.mkdir(parents=True, exist_ok=True)
            if install_home.exists():
                shutil.rmtree(install_home)
            shutil.move(str(staged_home), install_home)

        if not has_java_binary(install_home):
            raise RuntimeError(f"Prepared JDK is missing java executable: {install_home}")

        write_metadata(install_home, spec, version, source_url)

    ensure_jmods(install_home, spec, jmods_url, jmods_archive_path)
    log(f"    ready : {install_home}")
    return install_home


def ensure_jmods(install_home: Path, spec: TargetSpec, jmods_url: str, archive_path: Path) -> None:
    if has_jmods(install_home):
        log(f"    jmods reuse : {install_home / 'jmods'}")
        return

    if not archive_path.is_file() or archive_path.stat().st_size == 0:
        log(f"    download -> {archive_path.name}")
        download_file(jmods_url, archive_path)
    else:
        log(f"    archive reuse -> {archive_path.name}")

    with tempfile.TemporaryDirectory(prefix=f"mooinfo-{spec.key}-jmods-") as tmp_dir:
        extract_root = Path(tmp_dir) / "extract"
        extract_root.mkdir(parents=True, exist_ok=True)
        log(f"    extract -> {archive_path.name}")
        if spec.archive_type == "zip":
            safe_extract_zip(archive_path, extract_root)
        else:
            safe_extract_tar(archive_path, extract_root)

        discovered_jmods = locate_jmods_dir(extract_root)
        log(f"    jmods  -> {discovered_jmods}")
        install_jmods(install_home, discovered_jmods)

    if not has_jmods(install_home):
        raise RuntimeError(f"Prepared JDK is missing jmods: {install_home / 'jmods'}")


def java_release_fields(home: Path) -> dict[str, str]:
    """Read the exact Temurin identity from the setup-java JDK release file."""
    fields = dict(re.findall(r'^([A-Z_]+)="([^"\n]*)"$', (home / "release").read_text(encoding="utf-8"), re.M))
    return fields


def ci_temurin_release(home: Path, version: str) -> str:
    fields = java_release_fields(home)
    name = fields.get("IMPLEMENTOR_VERSION", "")
    if (fields.get("IMPLEMENTOR") != "Eclipse Adoptium"
            or not re.fullmatch(r"Temurin-" + re.escape(version) + r"(?:\.[0-9]+)*\+[0-9]+", name)
            or fields.get("JAVA_RUNTIME_VERSION", "").removesuffix("-LTS") != name.removeprefix("Temurin-")):
        raise ValueError("setup-java did not provide the expected exact Temurin JDK release")
    return "jdk-" + name.removeprefix("Temurin-")


def verify_setup_java_platform(home: Path, spec: TargetSpec) -> None:
    fields = java_release_fields(home)
    os_names = {"mac": {"darwin"}, "windows": {"windows", "windows_nt"}, "linux": {"linux"}}[spec.platform_dir]
    arches = {"x64": {"amd64", "x86_64", "x64"}, "arm64": {"aarch64", "arm64"}}[spec.arch_dir]
    if (fields.get("OS_NAME", "").lower() not in os_names or fields.get("OS_ARCH", "").lower() not in arches
            or not has_java_binary(home)):
        raise ValueError("setup-java JDK platform/architecture does not match the packaging target")


def exact_jmods_metadata(release: str, spec: TargetSpec) -> dict:
    params = urllib.parse.urlencode({"architecture": spec.adoptium_arch, "image_type": "jmods",
                                    "os": spec.adoptium_os, "jvm_impl": "hotspot",
                                    "heap_size": "normal", "project": "jdk"})
    url = ("https://api.adoptium.net/v3/assets/release_name/eclipse/"
           + urllib.parse.quote(release, safe="") + "?" + params)
    request = urllib.request.Request(url, headers={"User-Agent": "MooInfo-JDK-Prep/1.2",
                                                   "Accept": "application/json"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                result = json.load(response)
            break
        except (OSError, http.client.HTTPException):
            if attempt == 2:
                raise
            time.sleep(2 ** attempt)
    if result.get("release_name") != release:
        raise ValueError("Adoptium returned a different JDK release")
    matches = [b for b in result["binaries"] if all(b.get(k) == v for k, v in
        {"architecture": spec.adoptium_arch, "image_type": "jmods", "os": spec.adoptium_os,
         "jvm_impl": "hotspot", "heap_size": "normal", "project": "jdk"}.items())]
    if len(matches) != 1:
        raise ValueError("Expected one official matching JMOD archive")
    metadata = matches[0]["package"]
    if (not re.fullmatch(r"[0-9a-f]{64}", metadata.get("checksum", ""))
            or not isinstance(metadata.get("size"), int) or metadata["size"] <= 0
            or not metadata.get("name", "").endswith("." + spec.archive_suffix)
            or not metadata.get("link", "").startswith("https://github.com/adoptium/")):
        raise ValueError("Invalid official JMOD metadata")
    return metadata


def archive_matches(path: Path, metadata: dict) -> bool:
    if not path.is_file() or path.is_symlink() or path.stat().st_size != metadata["size"]:
        return False
    digest = hashlib.sha256()
    with path.open("rb") as file:
        while chunk := file.read(1024 * 1024):
            digest.update(chunk)
    return digest.hexdigest() == metadata["checksum"]


def cached_exact_jmods(project_root: Path, release: str, spec: TargetSpec) -> tuple[Path, dict]:
    """Re-verify restored cache bytes against the official same-release JMOD checksum."""
    metadata = exact_jmods_metadata(release, spec)
    archive = project_root / "downloads" / "jmods" / f"{release}-{spec.key}.{spec.archive_suffix}"
    if not archive_matches(archive, metadata):
        archive.unlink(missing_ok=True)
        download_file(metadata["link"], archive)
        if not archive_matches(archive, metadata):
            archive.unlink(missing_ok=True)
            raise ValueError("Downloaded exact JMOD archive failed official SHA-256/size")
    else:
        log(f"    verified exact JMOD cache: {archive.name}")
    return archive, metadata


def prepare_setup_java(project_root: Path, version: str, spec: TargetSpec, home: Path,
                       cache_only: bool = False) -> Path:
    release = ci_temurin_release(home, version)
    if not cache_only:
        verify_setup_java_platform(home, spec)
    archive, metadata = cached_exact_jmods(project_root, release, spec)
    if cache_only:
        return archive
    install_home = project_root / "jdks" / spec.platform_dir / spec.arch_dir / "home"
    install_from_existing_java_home(install_home, home)
    # Install the exact independently hashed JMOD archive even if setup-java
    # happens to supply jmods. Never mix a newer patch with an older runtime.
    with tempfile.TemporaryDirectory(prefix=f"mooinfo-{spec.key}-jmods-") as tmp_dir:
        root = Path(tmp_dir)
        if spec.archive_type == "zip":
            safe_extract_zip(archive, root)
        else:
            safe_extract_tar(archive, root)
        install_jmods(install_home, locate_jmods_dir(root))
    verify_setup_java_platform(install_home, spec)
    if ci_temurin_release(install_home, version) != release or not has_jmods(install_home):
        raise ValueError("Prepared setup-java JDK/JMOD identity mismatch")
    write_metadata(install_home, spec, version, f"setup-java:{release}")
    meta_path = install_home / ".mooinfo-jdk.json"
    provenance = json.loads(meta_path.read_text(encoding="utf-8"))
    provenance.update({"exactRelease": release, "jmodsSource": metadata["link"],
                       "jmodsSha256": metadata["checksum"]})
    meta_path.write_text(json.dumps(provenance, indent=2) + "\n", encoding="utf-8")
    log(f"    verified setup-java native JDK + exact JMODs: {release}")
    return install_home


def main(argv: Iterable[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--targets",
        required=False,
        help="Comma-separated targets to prepare. Supported: mac-x64, mac-arm64, windows-x64, linux-x64, all",
    )
    parser.add_argument("--version", default="25", help="Temurin feature version to download. Default: 25")
    parser.add_argument(
        "--project-root",
        default=Path(__file__).resolve().parents[1],
        type=Path,
        help="Repository root. Defaults to the current MooInfo repository root.",
    )
    parser.add_argument(
        "--java-home",
        type=Path,
        help="Reuse an existing Java home instead of downloading a JDK archive.",
    )
    parser.add_argument("--ci-release", action="store_true", help="Output the exact setup-java Temurin release for CI cache keys.")
    parser.add_argument("--ci-setup-java", action="store_true", help="Reuse the verified exact native setup-java home and matching official JMOD archive.")
    parser.add_argument("--ci-cache-jmods-only", action="store_true", help="Warm exact JMOD archive cache without building or copying a JDK.")
    parser.add_argument("--force", action="store_true", help="Delete cached archive and installed JDK before preparing.")
    parser.add_argument("--resolve-only", action="store_true", help="Print the resolved plan without downloading anything.")
    args = parser.parse_args(list(argv) if argv is not None else None)

    if args.ci_release or args.ci_setup_java or args.ci_cache_jmods_only:
        if sum((args.ci_release, args.ci_setup_java, args.ci_cache_jmods_only)) != 1 or args.force or args.resolve_only or args.java_home:
            parser.error("Choose a single CI mode without local override options")
        home = Path(os.environ["JAVA_HOME"]).resolve()
        if args.ci_release:
            print(ci_temurin_release(home, args.version))
            return 0
        if not args.targets:
            parser.error("--targets required for JMOD preparation")
        for spec in parse_targets(args.targets):
            prepare_setup_java(args.project_root.resolve(), args.version, spec, home, args.ci_cache_jmods_only)
        return 0

    if not args.targets:
        parser.error("--targets required")
    try:
        targets = parse_targets(args.targets)
    except ValueError as exc:
        parser.error(str(exc))
        return 2

    project_root = args.project_root.resolve()
    java_home_override = args.java_home.resolve() if args.java_home else None
    for spec in targets:
        prepare_target(project_root, str(args.version), spec, args.force, args.resolve_only, java_home_override)

    return 0


if __name__ == "__main__":
    sys.exit(main())



