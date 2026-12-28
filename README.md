# MooInfo
![logo](assets/windows/MooInfo.ico)

Visual implementation of OSHI, to view information about the system and hardware.

MooInfo Classic is a lightweight, read-only local system information and monitoring tool built with Java, OSHI, Swing and FlatLaf. It does not run a background service, upload hardware data, clean disks, or terminate processes.

### New in 1.2.1

- FlatLaf macOS Dark is the default theme for new profiles; automatic update checks and verified silent downloads are enabled. Existing preferences remain unchanged.

### New in 1.2.0

- **Classic Overview + Dashboard**: retain the original overview, navigate 11 grouped views with a compact collapsible sidebar, and see live CPU, memory, storage, network and top-process readings.
- **Accurate, lightweight monitoring**: only the visible page samples; pause, manual refresh and minimized-window suspension are available. Counter resets, device changes and unsupported values are handled explicitly. Dashboard trends are in memory only.
- **Hardware and diagnostics**: CPU/core classes where reliably supported, memory and swap, physical disks / APFS shared containers / volumes, interface traffic and local proxy indicators, searchable/sortable processes, USB tree, and battery status (desktop systems show an empty state). Hardware and platform limitations are labelled unavailable rather than guessed.
- **Privacy by default**: environment values and sensitive identifiers are concealed; the diagnostic report previews an allowlisted, redacted snapshot and supports copying or explicit local saving as Markdown, JSON or CSV.
- **Appearance**: English and simplified Chinese (Settings → Language; restart to apply), light/dark themes, compact layouts, remembered window size, Cmd/Ctrl+1–9 navigation, Cmd/Ctrl+R refresh, Cmd/Ctrl+B sidebar, Cmd/Ctrl+Shift+P pause.
- **Secure updating**: the signed restart update flow and rollback remain unchanged; package checks and native UI regression cover Linux (Xvfb), macOS and Windows in CI.

The latest stable release is available on the [Releases page](https://github.com/rememberber/MooInfo/releases). Platform-specific hardware capabilities depend on OSHI and OS permissions; no elevated access is required.
## Supported platforms
![Windows](https://img.shields.io/badge/Windows-0078D6?style=for-the-badge&logo=windows&logoColor=A8E4A0)
![Linux](https://img.shields.io/badge/Linux-FCC624?style=for-the-badge&logo=linux&logoColor=black)
![macOS](https://img.shields.io/badge/mac%20os-000000?style=for-the-badge&logo=macos&logoColor=black)

## Screenshot

MooInfo 1.2.0 dashboard (synthetic demo data, not a real machine or user profile):

![Dashboard dark](screenshot/dashboard_1.2.0_dark_demo.png)
![Dashboard light, simplified Chinese](screenshot/dashboard_1.2.0_light_zh_demo.png)

Classic screenshots from previous versions are retained below for reference.

![Overview](screenshot/overview_mac.png)
![CPU](screenshot/cpu_mac.png)
![Memory](screenshot/memory_mac.png)
![Detail](screenshot/detail_mac.png)
![Network](screenshot/network_mac.png)
![Power](screenshot/power_mac.png)
![Processes](screenshot/processes_mac.png)
![Storage](screenshot/storage_mac.png)
![Variables](screenshot/variables_mac.png)
![USB](screenshot/usb_windows.png)

More themes:

![Theme](screenshot/theme_windows.png)

[More Screenshot on Windows](screenshot/)
## Download
[https://github.com/rememberber/MooInfo/releases](https://github.com/rememberber/MooInfo/releases)  
[https://gitee.com/zhoubochina/MooInfo/releases](https://gitee.com/zhoubochina/MooInfo/releases)  

## Thanks to
[FlatLaf](https://github.com/JFormDesigner/FlatLaf)  
[oshi](https://github.com/oshi/oshi)  
[Hutool](http://hutool.cn/)  
[iconfont](https://www.iconfont.cn/)  

## Development considerations
Build with **JDK 25** and Maven; set IntelliJ IDEA's Project SDK and language level to **25**.
Run `mvn clean test` to compile and test the project. Run `python3 scripts/native_ui_smoke.py` on a native display (or Xvfb on Linux) for isolated real Swing light/dark regression; it uses disposable profiles, disables updates, and checks all 11 pages without modifying installed apps.


Installer builds bundle Temurin 25, prepared by `scripts/prepare_jdks.py`.
Temurin 25 no longer ships `jmods` inside the JDK archive, so the script also downloads the matching jmods package. JavaPackager needs that directory to build the bundled runtime.
If you previously prepared JDK 21, or a JDK 25 cache without `jmods`, refresh it before packaging:

```sh
python3 scripts/prepare_jdks.py --targets all --force
```

You can replace `all` with `mac-arm64`, `mac-x64`, `windows-x64`, or `linux-x64` for a single target.

Before your first start, **set the IntelliJ IDEA as below**, then **maven clean**:
![considerations](assets/material/gui_build.png)

### Secure restart updates (from 1.1.7)

For new profiles, the default theme is **Flat macOS Dark**; automatic update checks and silent verified downloads are both enabled by default. Saved preferences are preserved. MooInfo checks the latest published stable release shortly after startup and hourly when enabled. With automatic download enabled, it verifies the product-specific Ed25519 manifest and SHA-256 of the exact native update package before displaying **Restart and update**. Installation still needs your confirmation.

- macOS: a writable, normally installed `MooInfo.app` can restart and replace itself without an Apple Developer ID certificate; the native bundle is also checked with macOS codesign.
- Windows/Linux: official standalone portable directories with the bundled Java runtime can restart-update. System-managed installations (e.g. Program Files or DEB/RPM) use the official installer manually.
- Settings are backed up after the old process exits. Successful updates retain the previous application for seven days; an unconfirmed recovery is never automatically removed. The updater does not forcibly kill an app or overwrite changed settings.
- For 1.1.6 and older, install 1.1.7 manually once to enter the new signed update channel.

See [restart update and recovery](RESTART_UPDATE.md) for supported installation layouts, release preparation and recovery steps.
