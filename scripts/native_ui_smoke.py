#!/usr/bin/env python3
"""Run real Swing UI smoke checks using disposable profiles, not the user's app/settings.

With no --classpath-file, Maven compiles tests and resolves the project classpath first.
CI already compiles once and passes the resulting file. Requires a native display
(or Linux Xvfb), JDK 25, and Python 3.9+.
"""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import re
import shutil
import signal
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
MAIN = "com.luoboduner.moo.info.ui.form.InfoNativeUiSmoke"
THEMES = {"light": "Flat Light", "dark": "Flat macOS Dark"}
MARKER = "MOOINFO_NATIVE_UI_FIXTURE"
SAFE_LINE = re.compile(r"^MOOINFO_UI_SMOKE_(?:OK|FAIL) [A-Za-z0-9_.=, -]+$")


def java_binary() -> Path:
    exe = "java.exe" if os.name == "nt" else "java"
    home = os.environ.get("JAVA_HOME")
    binary = Path(home, "bin", exe) if home else Path(shutil.which(exe) or exe)
    if not binary.is_file():
        raise RuntimeError("JDK 25 java executable not found")
    return binary.resolve()


def build_classpath(output: Path) -> None:
    maven = shutil.which("mvn.cmd" if os.name == "nt" else "mvn")
    if not maven:
        raise RuntimeError("Maven not found")
    # No packaging/release/install execution; only compile + resolved dependencies.
    subprocess.run(
        [maven, "--batch-mode", "--no-transfer-progress", "-Djava.awt.headless=true",
         "-DskipTests", "test-compile", "dependency:build-classpath", f"-Dmdep.outputFile={output}"],
        cwd=ROOT, check=True, timeout=300,
    )


def fixture_env(base: Path, java: Path) -> dict[str, str]:
    """Use only OS/display essentials. Never inherit secrets, proxy tokens, or user profile."""
    home = base / "home"
    temp = base / "tmp"
    env = {
        "HOME": str(home), "USERPROFILE": str(home), "CFFIXED_USER_HOME": str(home),
        "APPDATA": str(home / "AppData" / "Roaming"),
        "LOCALAPPDATA": str(home / "AppData" / "Local"),
        "XDG_CONFIG_HOME": str(home / ".config"),
        "XDG_CACHE_HOME": str(home / ".cache"),
        "XDG_DATA_HOME": str(home / ".local" / "share"),
        "TMPDIR": str(temp), "TEMP": str(temp), "TMP": str(temp),
        "MOOINFO_NATIVE_UI_FIXTURE": MARKER, "MOOINFO_SMOKE_TOKEN": "synthetic-token-not-real",
        "JAVA_HOME": str(java.parent.parent),
    }
    if os.name == "nt":
        system = os.environ.get("SystemRoot") or os.environ.get("WINDIR")
        if not system:
            raise RuntimeError("Windows SystemRoot is required")
        system_path = Path(system)
        env.update({
            "SystemRoot": system, "WINDIR": system,
            "COMSPEC": str(system_path / "System32" / "cmd.exe"),
            "HOMEDRIVE": home.drive, "HOMEPATH": str(home)[len(home.drive):],
            "PATH": os.pathsep.join([str(java.parent), str(system_path / "System32"),
                                    system, str(system_path / "System32" / "Wbem")]),
        })
    else:
        env["PATH"] = os.pathsep.join([str(java.parent), "/usr/bin", "/bin", "/usr/sbin", "/sbin", "/usr/local/bin"])
        env["LANG"] = "en_US.UTF-8" if os.uname().sysname == "Darwin" else "C.UTF-8"
        # Xvfb/run's local display and authority are required for the actual Swing window.
        for key in ("DISPLAY", "XAUTHORITY"):
            if key in os.environ:
                env[key] = os.environ[key]
    return env


def run_theme(theme: str, classpath: str, java: Path, version: str, soak: int) -> None:
    with tempfile.TemporaryDirectory(prefix="mooinfo-native-ui-") as temporary:
        base = Path(temporary).resolve()
        home = base / "home"
        temp = base / "tmp"
        config = home / ".MooInfo" / "config"
        config.mkdir(parents=True)
        temp.mkdir()
        # Guard marker is checked by Java before any App/config initialization.
        (home / ".mooinfo-ui-fixture").write_text(MARKER, encoding="utf-8")
        (config / "config.setting").write_text(
            "uiLanguage=en\n[setting.common]\nautoCheckUpdate=false\nautoDownloadUpdate=false\n"
            f"beforeVersion={version}\n"
            "[setting.normal]\ndefaultMaxWindow=false\n"
            f"[setting.appearance]\ntheme={THEMES[theme]}\nfont=Dialog\nfontSize=13\n",
            encoding="utf-8",
        )
        # Do not emit real host info or exception messages to CI or user chat.
        log_config = base / "logback-smoke.xml"
        log_config.write_text(
            '<configuration><appender name="safe" class="ch.qos.logback.core.ConsoleAppender">'
            '<encoder><pattern>MOOINFO_UI_LOG %level %logger%n%nopex</pattern></encoder>'
            '</appender><root level="ERROR"><appender-ref ref="safe"/></root></configuration>',
            encoding="utf-8",
        )
        cmd = [
            str(java), "-Djava.awt.headless=false", f"-Duser.home={home}",
            f"-Djava.io.tmpdir={temp}", f"-Djava.util.prefs.userRoot={home / 'prefs'}",
            f"-Djava.util.prefs.systemRoot={home / 'prefs-system'}",
            "-Djava.net.useSystemProxies=false", "-Duser.language=en", "-Duser.country=US",
            f"-Dlogback.configurationFile={log_config}", "-cp", classpath,
            MAIN, str(base), theme, str(soak),
        ]
        options = {"start_new_session": True} if os.name != "nt" else {}
        process = subprocess.Popen(cmd, cwd=base, env=fixture_env(base, java),
                                   stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                   text=True, encoding="utf-8", errors="replace", **options)
        try:
            output, _ = process.communicate(timeout=150)
        except subprocess.TimeoutExpired:
            # Stop only the isolated process/group started by this script.
            if os.name == "nt":
                process.kill()
            else:
                try:
                    os.killpg(process.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
            process.communicate(timeout=10)
            raise RuntimeError(f"Native UI smoke timed out ({theme})") from None
        safe_lines = [line for line in output.splitlines() if SAFE_LINE.fullmatch(line)]
        app_errors = sum(line.startswith("MOOINFO_UI_LOG ERROR com.luoboduner.") for line in output.splitlines())
        for line in safe_lines:
            print(line, flush=True)
        if process.returncode or not any(line.startswith("MOOINFO_UI_SMOKE_OK ") for line in safe_lines):
            # Deliberately omit raw output, which could include host data.
            raise RuntimeError(f"Native UI smoke failed ({theme}); exit={process.returncode}, appErrorCount={app_errors}")
        if app_errors:
            raise RuntimeError(f"Native UI smoke logged {app_errors} application errors ({theme})")
        if (home / ".mooinfo-ui-fixture").read_text(encoding="utf-8") != MARKER:
            raise RuntimeError("Isolated profile marker changed")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classpath-file", type=Path, help="re-use output from Maven dependency:build-classpath")
    parser.add_argument("--theme", choices=("light", "dark", "both"), default="both")
    parser.add_argument("--soak-seconds", type=int, choices=range(2, 31), default=8)
    args = parser.parse_args()
    version = ET.parse(ROOT / "pom.xml").getroot().findtext("{http://maven.apache.org/POM/4.0.0}version")
    if not version or not re.fullmatch(r"\d+\.\d+\.\d+", version):
        raise RuntimeError("Expected a synchronized stable release version in pom.xml")
    java = java_binary()
    with tempfile.TemporaryDirectory(prefix="mooinfo-ui-classpath-") as directory:
        classpath_file = args.classpath_file.resolve() if args.classpath_file else Path(directory) / "classpath.txt"
        if not args.classpath_file:
            build_classpath(classpath_file)
        classes = ROOT / "target" / "classes"
        test_classes = ROOT / "target" / "test-classes"
        if not classes.is_dir() or not test_classes.is_dir():
            raise RuntimeError("Compile project and test classes first")
        classpath = os.pathsep.join((str(test_classes), str(classes), classpath_file.read_text(encoding="utf-8").strip()))
        for theme in THEMES if args.theme == "both" else (args.theme,):
            run_theme(theme, classpath, java, version, args.soak_seconds)


if __name__ == "__main__":
    main()
