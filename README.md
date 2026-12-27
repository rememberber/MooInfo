# MooInfo
![logo](assets/windows/MooInfo.ico)

Visual implementation of OSHI, to view information about the system and hardware.

Such as OS, processes, memory, CPU, disks, devices, sensors, etc.
## Supported platforms
![Windows](https://img.shields.io/badge/Windows-0078D6?style=for-the-badge&logo=windows&logoColor=A8E4A0)
![Linux](https://img.shields.io/badge/Linux-FCC624?style=for-the-badge&logo=linux&logoColor=black)
![macOS](https://img.shields.io/badge/mac%20os-000000?style=for-the-badge&logo=macos&logoColor=black)

## Screenshot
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
Run `mvn clean test` to compile and test the project.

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

MooInfo checks the latest published stable release shortly after startup and hourly when enabled. With automatic download enabled, it verifies the product-specific Ed25519 manifest and SHA-256 of the exact native update package before displaying **Restart and update**. Installation still needs your confirmation.

- macOS: a writable, normally installed `MooInfo.app` can restart and replace itself without an Apple Developer ID certificate; the native bundle is also checked with macOS codesign.
- Windows/Linux: official standalone portable directories with the bundled Java runtime can restart-update. System-managed installations (e.g. Program Files or DEB/RPM) use the official installer manually.
- Settings are backed up after the old process exits. Successful updates retain the previous application for seven days; an unconfirmed recovery is never automatically removed. The updater does not forcibly kill an app or overwrite changed settings.
- For 1.1.6 and older, install 1.1.7 manually once to enter the new signed update channel.

See [restart update and recovery](RESTART_UPDATE.md) for supported installation layouts, release preparation and recovery steps.
