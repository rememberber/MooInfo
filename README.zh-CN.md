<div align="center">
  <img src="assets/linux/MooInfo.png" alt="MooInfo 图标" width="96">
  <h1>MooInfo</h1>
  <p>支持 Windows、macOS 和 Linux 的轻量级、只读本地系统信息与监控工具。</p>
</div>

<p align="center">
  <a href="README.md">English</a> · 简体中文
</p>

[![最新版本](https://img.shields.io/github/v/release/rememberber/MooInfo)](https://github.com/rememberber/MooInfo/releases/latest) [![CI](https://github.com/rememberber/MooInfo/actions/workflows/check.yml/badge.svg)](https://github.com/rememberber/MooInfo/actions/workflows/check.yml) [![MIT 许可证](https://img.shields.io/badge/license-MIT-blue)](LICENSE) ![Java 25](https://img.shields.io/badge/Java-25-orange)

MooInfo Classic 基于 Java、OSHI、Swing 和 FlatLaf，将实时资源指标、硬件详情和注重隐私的诊断功能集中到一个桌面应用中，帮助你快速了解电脑的运行状态。无需账号，无需后台服务，不上传硬件信息到云端。

![深色实时仪表盘，模拟演示数据](screenshot/dashboard_1.2.0_dark_demo.png)

*图为 1.2.0 使用模拟数据的仪表盘，1.2.2 保留相同布局。*

## 下载与安装

**当前稳定版：[1.2.2](https://github.com/rememberber/MooInfo/releases/tag/v1.2.2)。** 官方原生安装包已内置 Temurin 25 运行时，普通用户无需单独安装 Java。

| 平台 | 推荐安装包 | 其他官方格式 |
| --- | --- | --- |
| macOS · Apple Silicon（M 系列） | [DMG](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-apple-silicon.dmg) | [PKG](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-apple-silicon.pkg) · [TAR.GZ](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-apple-silicon.tar.gz) |
| macOS · Intel（x64） | [DMG](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-intel.dmg) | [PKG](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-intel.pkg) · [TAR.GZ](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-mac-intel.tar.gz) |
| Windows · x64 | [EXE](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-windows-x64.exe) | [MSI](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-windows-x64.msi) · [便携版 ZIP](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-windows-x64.zip) |
| Linux · x64 | [DEB](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-linux-x64.deb) · [RPM](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-linux-x64-64.rpm) | [便携版 TAR.GZ](https://github.com/rememberber/MooInfo/releases/download/v1.2.2/MooInfo-1.2.2-linux-x64.tar.gz) |

- **macOS：** 打开 DMG，将 `MooInfo.app` 拖入 Applications（应用程序），再启动安装后的应用，不要直接运行 DMG 内的副本。如果系统提示安全警告，请遵循 macOS 正常安全流程，仅在确认信任官方来源后继续。
- **Windows：** 运行 EXE 或 MSI；也可以将完整便携版 ZIP 解压到当前用户可写的目录，运行其中的 MooInfo 可执行文件。
- **Linux：** 通过发行版的软件包管理器安装 DEB/RPM，或者将完整便携版 TAR.GZ 解压到用户可写目录后运行 MooInfo。需要图形桌面环境。

上表仅列出本项目实际发布的原生架构，不代表底层库支持的全部架构。硬件信息的可用性受操作系统和权限影响，普通监控无需管理员权限。

[GitHub Releases](https://github.com/rememberber/MooInfo/releases) 提供更新说明、安装包 SHA-256 摘要及历史版本。带产品和版本前缀的 `restart-update-*.zip` 和签名清单供应用内更新器使用，不是普通安装包。[Gitee Releases](https://gitee.com/zhoubochina/MooInfo/releases) 是历史镜像，可能落后于 GitHub，请通过 GitHub 获取当前支持的安装包。

## 核心功能

| 功能 | 可查看或使用的内容 |
| --- | --- |
| 经典概览与实时仪表盘 | 保留原有系统概览，实时查看 CPU、内存、存储、网络和高占用进程；最近 60 秒趋势仅保存在内存中。 |
| 硬件与资源 | 在可靠支持时查看 CPU 核心类型、物理内存和交换空间、物理磁盘与挂载卷（含 APFS 共享容器）、网卡流量和本地代理信息。 |
| 进程与设备 | 支持搜索、排序进程列表，查看 USB 设备树和电池状态；MooInfo 不终止进程或清理磁盘。 |
| 隐私诊断 | 默认隐藏敏感标识和环境变量值。预览白名单内的脱敏诊断报告，可复制或主动保存为 Markdown、JSON、CSV。 |
| 轻量监控 | 仅当前可见监控页面采样，支持手动刷新、暂停及最小化时停止采样；无法支持的指标明确标记为不可用。 |
| 个性化 | 11 个分类页面、可收起的侧栏、记忆窗口大小、深浅主题，以及简体中文和英文。 |

### 快速上手

1. 打开 **概览** 查看静态系统信息，或打开 **实时仪表盘** 查看实时资源指标。
2. 通过分组侧栏查看处理器、内存、存储、网络、进程、USB 设备、电源和环境变量。
3. 按需暂停或刷新监控；通过仪表盘右上角的 **报告** 按钮预览脱敏诊断快照，再决定复制或保存。
4. 在设置中调整外观、语言及自动更新选项。修改语言后重启应用生效。

新用户配置默认使用 **FlatLaf macOS Dark** 主题，已保存的个人设置保持不变。常用快捷键：Cmd/Ctrl+1–9 切换页面，Cmd/Ctrl+R 刷新，Cmd/Ctrl+B 收起/展开侧栏，Cmd/Ctrl+Shift+P 暂停。

![浅色简体中文仪表盘，模拟演示数据](screenshot/dashboard_1.2.0_light_zh_demo.png)

*浅色简体中文界面，使用 1.2.0 模拟数据。仓库原有旧版截图仍保留为历史文件，但不再作为当前界面示例。*

## 隐私与使用限制

系统信息与硬件监控在本地以只读方式执行，不上传硬件数据，也不运行外部监控服务。启用更新检查和下载时，应用会访问 GitHub。诊断报告仅在你主动操作时在本地生成，分享前请检查脱敏预览。

台式机可能没有电池信息；CPU 核心类型、传感器、存储等信息取决于 OSHI、操作系统与访问权限。无法获取的指标显示为不可用，而不是猜测。

## 自动更新与恢复

从 **1.2.1** 开始，新用户配置默认开启自动检查更新与验证后的静默下载，保留已有设置选择。两项均可在设置中调整。启用后应用会在启动不久进行检查，并在运行期间每小时检查。

签名重启更新机制始于 **1.1.7**：应用验证独立的 MooInfo Ed25519 签名清单及对应原生更新包的 SHA-256，验证成功才提供 **重启更新**。安装仍需你明确确认，不会未经许可强制重启。

| 安装方式 | 更新行为 |
| --- | --- |
| 用户可写、正常安装且保留原名、内置 Java 的 macOS 应用 | 验证更新包后替换、重启，并根据启动就绪状态回滚；检查原生 codesign。 |
| 官方、用户可写且内置 Java 的 Windows/Linux 便携版目录 | 验证更新包后替换、重启，并根据启动就绪状态回滚。 |
| 安装器或系统管理目录、不可写目录、开发/IDE 运行 | 不自行替换，使用官方安装包手动更新。 |

macOS 的 ad-hoc 代码签名不等于 Apple Developer ID 签名和公证，更新器不会绕过 Gatekeeper 或操作系统的安全限制。确认新版本启动成功后，旧应用会保留七天；未确认的恢复数据会继续保留。更新前备份配置，不会静默覆盖已变更的配置。

**1.1.6 及更早版本** 需要先手动安装一次当前官方安装包（1.1.7 是首个支持签名更新通道的版本）。请勿把内部更新 ZIP 当作安装包。适用安装目录、验证、清理和故障恢复详见 [重启更新与恢复说明（英文）](RESTART_UPDATE.md)。

### 版本亮点

- **1.2.2：** FlatLaf 核心、扩展及 IntelliJ 主题统一升级至 3.8.1，纳入中日韩字体、工具栏、重绘与原生库修复，保持原有界面及自动更新默认设置。
- **1.2.1：** 新配置默认使用 FlatLaf macOS Dark，默认开启自动检查和静默下载，保留已有设置，重启安装仍需确认。
- **1.2.0：** 实时仪表盘、分组侧栏、本地诊断报告、隐私默认设置、采样优化、紧凑布局、深浅主题和双语界面。
- **1.1.7：** 独立签名的重启更新、配置备份、启动就绪检查、回滚及有界清理。

完整版本历史请见 [GitHub Releases](https://github.com/rememberber/MooInfo/releases)。

## 源码开发

源码构建（不同于普通安装包）需要 **JDK 25**、Maven 和用于脚本的 Python 3。将 IntelliJ IDEA 的 Project SDK 和语言级别设为 25。使用 Swing Designer 编辑表单时，参考 [IDE GUI Designer 配置](assets/material/gui_build.png)。在图形桌面中，从 IDE 运行 `com.luoboduner.moo.info.App` 的 `main` 方法即可启动。IDE 启动不支持重启替换；涉及配置的测试请使用一次性配置。

```sh
mvn -B -ntp -Djava.awt.headless=true test
python3 -m unittest discover -s scripts -t .
```

在图形桌面运行原生 Swing 界面回归测试，测试使用一次性配置、禁用更新，不修改已安装应用或真实用户配置：

```sh
python3 scripts/native_ui_smoke.py
```

Linux 无图形显示时可在 Xvfb 中运行同一命令。[检查工作流](.github/workflows/check.yml) 覆盖 Linux、macOS 和 Windows。

原生打包需在具备对应平台工具链的系统上执行。例如 Apple Silicon macOS：

```sh
python3 scripts/prepare_jdks.py --targets mac-arm64
mvn -B -ntp clean package -Pmac-apple-silicon
```

| 原生平台 | JDK 准备目标 | Maven Profile |
| --- | --- | --- |
| macOS Apple Silicon | `mac-arm64` | `mac-apple-silicon` |
| macOS Intel | `mac-x64` | `mac-intel` |
| Windows x64 | `windows-x64` | `windows-x64` |
| Linux x64 | `linux-x64` | `linux-x64` |

准备脚本会下载对应的 Temurin 25 JDK 和独立 jmods 包，供 JavaPackager 构建运行时。缓存无效或陈旧时再使用 `--force` 刷新，无需每次重新下载全部架构。平台打包及验证步骤请参考 [安装包构建工作流](.github/workflows/build-installers.yml)，签名发布机制详见 [RESTART_UPDATE.md](RESTART_UPDATE.md)。

## 支持与许可证

发现问题时请提交 [GitHub Issues](https://github.com/rememberber/MooInfo/issues)，注明 MooInfo 版本、系统与架构、复现步骤，可按需附上已检查脱敏的报告或截图。请勿公开原始环境变量值、私人标识、凭据等敏感信息。

MooInfo 采用 [MIT 许可证](LICENSE)。感谢 [OSHI](https://github.com/oshi/oshi)、[FlatLaf](https://github.com/JFormDesigner/FlatLaf)、[Hutool](https://hutool.cn/) 和 [iconfont](https://www.iconfont.cn/)。
