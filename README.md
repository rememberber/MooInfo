<div align="center">
  <img src="assets/linux/MooInfo.png" alt="MooInfo logo" width="96">
  <h1>MooInfo</h1>
  <p>Lightweight, read-only system information and monitoring for Windows, macOS and Linux.</p>
</div>

<p align="center">
  English · <a href="README.zh-CN.md">简体中文</a>
</p>

[![Latest release](https://img.shields.io/github/v/release/rememberber/MooInfo)](https://github.com/rememberber/MooInfo/releases/latest) [![CI](https://github.com/rememberber/MooInfo/actions/workflows/check.yml/badge.svg)](https://github.com/rememberber/MooInfo/actions/workflows/check.yml) [![MIT license](https://img.shields.io/badge/license-MIT-blue)](LICENSE) ![Java 25](https://img.shields.io/badge/Java-25-orange)

MooInfo Classic helps you understand your computer at a glance. Built with Java, OSHI, Swing and FlatLaf, it brings live resource metrics, hardware details and privacy-conscious diagnostics together in a native desktop application. No account, background service or cloud upload of hardware data is required.

![Dark dashboard with synthetic demo data](screenshot/dashboard_1.2.0_dark_demo.png)

*Dashboard shown with synthetic demo data from 1.2.0; the same layout is retained in 1.2.2.*

## Download and install

**Current stable: [1.2.2](https://github.com/rememberber/MooInfo/releases/tag/v1.2.2).** Official native packages include the Temurin 25 runtime. You do not need to install Java separately to use them.

| Platform | Recommended installer | Other official formats |
| --- | --- | --- |
| macOS · Apple Silicon (M-series) | [DMG](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-apple-silicon.dmg) | [PKG](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-apple-silicon.pkg) · [TAR.GZ](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-apple-silicon.tar.gz) |
| macOS · Intel (x64) | [DMG](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-intel.dmg) | [PKG](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-intel.pkg) · [TAR.GZ](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-intel.tar.gz) |
| Windows · x64 | [EXE](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-windows-x64.exe) | [MSI](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-windows-x64.msi) · [Portable ZIP](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-windows-x64.zip) |
| Linux · x64 | [DEB](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-linux-x64.deb) · [RPM](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-linux-x64-64.rpm) | [Portable TAR.GZ](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-linux-x64.tar.gz) |

- **macOS:** open the DMG and drag `MooInfo.app` into Applications. Launch the installed application, not the copy mounted in the DMG. If macOS shows a security prompt, follow its normal security controls and proceed only if you trust the official download.
- **Windows:** run the EXE or MSI; alternatively extract the complete portable ZIP to a user-writable folder and launch the bundled MooInfo executable.
- **Linux:** install the DEB/RPM with your distribution's package manager, or extract the complete portable TAR.GZ to a user-writable folder and launch MooInfo. A graphical desktop is required.

The download table lists architectures for which we publish packages, not every architecture supported by the underlying libraries. Hardware capabilities vary with operating system and permissions. Elevated access is not required for normal monitoring.

See [all GitHub releases](https://github.com/rememberber/MooInfo/releases) for release notes, asset SHA-256 digests and older versions. Files named `restart-update-*.zip` (with the product/version prefix) and the signed update manifest are for the integrated updater, not the normal installation path. The [Gitee releases page](https://gitee.com/zhoubochina/MooInfo/releases) is a historical mirror and may lag GitHub; use GitHub for current supported installers.

## What you can do

| Feature | What it shows or does |
| --- | --- |
| Overview and Dashboard | Original system overview plus real-time CPU, memory, storage, network and top-process readings; 60-second trend history held only in memory. |
| Hardware and resources | CPU/core classes when reliably available, physical memory and swap, storage devices and mounted volumes (including APFS shared containers), and network interface traffic/local proxy indicators. |
| Processes and devices | Searchable, sortable process list, USB device tree and battery status. MooInfo does not terminate processes or clean disks. |
| Privacy-conscious diagnostics | Sensitive identifiers and environment values are concealed by default. Preview an allowlisted, redacted report; copy it or explicitly save it as Markdown, JSON or CSV. |
| Lightweight monitoring | Only the visible monitor page samples, with manual refresh, pause and suspension when minimized. Unsupported measurements are marked unavailable, not guessed. |
| Personalization | Eleven grouped views, collapsible sidebar, remembered window size, light/dark themes, English and Simplified Chinese. |

### First use

1. Open **Overview** for static system information, or **Dashboard** for live metrics.
2. Use the grouped sidebar to inspect CPU, memory, storage, network, processes, USB devices, power or environment variables.
3. Pause or refresh measurements when needed; use the Dashboard's **Report** button to preview a redacted diagnostic snapshot before copying or saving it.
4. Adjust the appearance, language and updater preferences in Settings. Language changes take effect after restart.

The default appearance for new profiles is **FlatLaf macOS Dark**. Existing saved preferences remain unchanged. Useful shortcuts: Cmd/Ctrl+1–9 to navigate, Cmd/Ctrl+R to refresh, Cmd/Ctrl+B to toggle the sidebar, and Cmd/Ctrl+Shift+P to pause.

![Light dashboard in Simplified Chinese with synthetic demo data](screenshot/dashboard_1.2.0_light_zh_demo.png)

*Light theme, Simplified Chinese; synthetic 1.2.0 dashboard. Older screenshots are retained in the repository as historical files, not current UI references.*

## Privacy and limitations

System/hardware monitoring is local and read-only. The app does not upload hardware readings or run an external monitoring service. Update checks and package downloads contact GitHub when enabled. Diagnostic reports are created locally on your request; review the preview before sharing any exported report.

Battery details may be unavailable on desktops; CPU core classes, sensors, storage and other information depend on OSHI, the operating system and access permissions. The app reports unavailable values rather than inventing them.

## Updates and recovery

Automatic update checks and verified silent downloads are enabled by default for new profiles in **1.2.1**; existing preferences stay unchanged. You can change either option in Settings. When enabled, the app checks shortly after startup and hourly while running.

The signed restart updater (introduced in **1.1.7**) verifies the independently signed MooInfo Ed25519 manifest and SHA-256 of the matching native update archive before offering **Restart and update**. Installation requires your explicit confirmation; no unattended restart is forced.

| Installation layout | Update behavior |
| --- | --- |
| Writable, normally installed original macOS app bundle with bundled Java | Verified replacement, restart and readiness-based rollback; native codesign is checked. |
| Official user-writable portable Windows/Linux directory with bundled Java | Verified replacement, restart and readiness-based rollback. |
| Installer/system-managed or non-writable location, development/IDE launch | Manual official installation rather than self-replacement. |

macOS ad-hoc code signing is distinct from Apple Developer ID signing and notarization; the updater does not bypass Gatekeeper or the operating system's security checks. The previous app is retained for seven days after confirmed successful startup; uncertain recovery data is preserved. Settings are backed up and changed settings are never silently overwritten.

If you are on **1.1.6 or earlier**, install a current official package manually once (1.1.7 was the first signed-channel version). Do not download the internal updater archive manually. For supported layouts, verification, cleanup and recovery, see [Restart update and recovery](RESTART_UPDATE.md).

### Release highlights

- **1.2.2:** FlatLaf core, extras and IntelliJ themes updated to 3.8.1, including upstream CJK font, toolbar, repaint and native-library fixes; the existing UI and updater defaults are unchanged.
- **1.2.1:** FlatLaf macOS Dark and both update preferences are enabled as defaults for new profiles; existing choices and explicit restart confirmation are preserved.
- **1.2.0:** Dashboard, grouped sidebar, local diagnostic reports, privacy defaults, live sampling improvements, compact layouts, light/dark themes and bilingual UI.
- **1.1.7:** independently signed restart updates with backup, readiness verification, rollback and bounded cleanup.

Full release history is on [GitHub Releases](https://github.com/rememberber/MooInfo/releases).

## Development

The source build (unlike the installed app) requires **JDK 25**, Maven and Python 3 for scripts. Set IntelliJ IDEA's Project SDK and language level to 25. If working on Swing Designer forms, use the [IDE GUI Designer configuration](assets/material/gui_build.png). To launch from the IDE, run `com.luoboduner.moo.info.App` (its `main` method) on a graphical desktop. An IDE launch is not eligible for restart replacement; use a disposable profile for sensitive testing.

```sh
mvn -B -ntp -Djava.awt.headless=true test
python3 -m unittest discover -s scripts -t .
```

Compile and run the native Swing UI regression with a disposable profile on a graphical desktop (no installed app or profile is modified; updates are disabled by the test):

```sh
python3 scripts/native_ui_smoke.py
```

On Linux, run the same command under Xvfb if required. The [check workflow](.github/workflows/check.yml) exercises Linux, macOS and Windows.

Native packaging requires the matching platform toolchain. For example, on Apple Silicon macOS:

```sh
python3 scripts/prepare_jdks.py --targets mac-arm64
mvn -B -ntp clean package -Pmac-apple-silicon
```

| Native platform | JDK preparation target | Maven profile |
| --- | --- | --- |
| macOS Apple Silicon | `mac-arm64` | `mac-apple-silicon` |
| macOS Intel | `mac-x64` | `mac-intel` |
| Windows x64 | `windows-x64` | `windows-x64` |
| Linux x64 | `linux-x64` | `linux-x64` |

The preparation script downloads the matching Temurin 25 JDK and separate jmods package for JavaPackager. Use `--force` to refresh an invalid or stale cache, rather than routinely redownloading all targets. See [native installer workflow](.github/workflows/build-installers.yml) for platform packaging and verification; release signing is documented in [RESTART_UPDATE.md](RESTART_UPDATE.md).

## Support and license

Report a bug using [GitHub Issues](https://github.com/rememberber/MooInfo/issues), with the MooInfo version, OS/architecture, steps to reproduce and a reviewed redacted report or screenshot if helpful. Do not post raw environment values, private identifiers, credentials or other sensitive information.

MooInfo is released under the [MIT license](LICENSE). Thanks to [OSHI](https://github.com/oshi/oshi), [FlatLaf](https://github.com/JFormDesigner/FlatLaf), [Hutool](https://hutool.cn/) and [iconfont](https://www.iconfont.cn/).
