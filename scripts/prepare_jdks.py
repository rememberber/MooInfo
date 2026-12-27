#!/usr/bin/env python3
"""Download and normalize packaged JDKs into the repository-local jdks/ cache."""

from __future__ import annotations

import argparse
import json
import http.client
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


def main(argv: Iterable[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--targets",
        required=True,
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
    parser.add_argument("--force", action="store_true", help="Delete cached archive and installed JDK before preparing.")
    parser.add_argument("--resolve-only", action="store_true", help="Print the resolved plan without downloading anything.")
    args = parser.parse_args(list(argv) if argv is not None else None)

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



