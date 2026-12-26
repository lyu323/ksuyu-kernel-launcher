# KSUYU 内核驱动器（Kernel Driver）

**主体是内核侧驱动源码与构建产物，不是 App。**
`kernel/` 是 KernelSU v3.3.2 内核模块（LKM）完整源码，编译产物 `kernelsu.ko`
才是真正加载进内核、实现 su 与授权管理的驱动器；
`src/` 里的「内核驱动器」App 只是**配套的只读诊断与用户确认式加载前端**。

与管理器仓库 [lyu323/ksulyu](https://github.com/lyu323/ksulyu) 的关系：
本仓库独立维护「驱动」这一层（源码、构建链、18 份产物、加载说明），
管理器仓库负责 App 与完整发布链；两边共用同一张固定发布证书
（`6b5e159b…`），因此驱动与管理器能互相授信。

## 仓库内容（完整）

| 路径 | 内容 |
|---|---|
| `kernel/` | **内核驱动源码 162 个文件**：Kbuild / Makefile / Kconfig、core、hook（arm64/x86_64/riscv64）、selinux、supercall、allowlist、app_profile、feature、sulog、infra、manager 证书校验、preinit runner（nolibc） |
| `uapi/` | 用户态与内核共用的 6 个 UAPI 头（GPL-2.0-only + Linux-syscall-note） |
| `.github/workflows/build-lkm.yml` + `ddk-lkm.yml` | 官方 DDK 容器矩阵：9 KMI × aarch64/x86_64 = 18 份 .ko |
| `.github/workflows/build-driver.yml` | 「完整驱动器」一键构建：编译、校验 18 份资产、校验内置证书哈希、发布 |
| `build-driver.sh` | 本地 Docker 复现脚本（与 CI 同镜像、同授信参数） |
| `prebuilt/lkm/` | 已验证的 18 份匹配证书 `kernelsu.ko`（与 ksulyu Release 逐字节一致） |
| `src/` + `build.sh` | 配套 App 前端源码（纯 Java、零权限、零联网） |
| `scripts/verify_driver.py` | 18 份产物的 ELF / 证书哈希 / vermagic / 校验值门禁 |
| `tools/check_driver.py` | 完整性自检（CI 门禁，支持 `--json`）：源码、UAPI、18 份 .ko 的 ELF/SHA256/证书哈希/包名/KMI 覆盖 |
| `prebuilt/SHA256SUMS.txt` | 18 份预编译 LKM 的校验值 |
| `DRIVER.md` | 驱动架构、KMI 对照、证书授信、加载/卸载与风险须知 |

## 驱动做了什么

- 内核层 su 与授权管理：allowlist、UID 策略、App Profile（UID/GID/groups/能力/SELinux 域/挂载可见性）
- 管理器身份校验：`kernel/manager/apk_sign.c` 按编译时写入的
  `KSU_EXPECTED_SIZE` / `KSU_EXPECTED_HASH` 校验管理器 APK v2 签名证书，
  匹配才授信（`crown_manager`）；这就是「官方管理器显示超级用户、自签管理器不显示」的根因
- 特性：kernel_umount、selinux_hide、模块黑名单、sulog、adb_root 等（按需开启）
- LKM 模式：加载进设备原有内核，不替换 boot 里的内核；OTA 更友好
- 用户态配套：`ksud`（模块系统、镜像修补）、`ksuinit`（早期 init）、管理器 APK

## 构建（可复现）

```bash
# 单个 KMI
bash build-driver.sh android12-5.10
# 官方 9 个 KMI 全量
bash build-driver.sh all
```

或在 GitHub Actions 手动运行 `Build Complete Kernel Driver`。
授信参数（与 ksulyu 固定证书一致）：

```
KSU_PACKAGE_NAME=me.weishu.kernelsu
KSU_EXPECTED_SIZE=0x0351
KSU_EXPECTED_HASH=6b5e159bec47c3b9981fa920188f19f9002f7761ff3e0688e889b84d16f861d2
```

## 加载（用户确认后才执行）

标准 `ksud insmod <.ko>` / `insmod <.ko>`，卸载 `rmmod kernelsu`。
KMI 必须与 `uname -r` 推断的接口一致；内核版本与 Android 版本不一定一致，
SubLevel 不属于 KMI。刷/加载前备份 boot / init_boot 与数据。
详见 [DRIVER.md](DRIVER.md) 与
[KernelSU 官方安装文档](https://kernelsu.org/zh_CN/guide/installation)。

## 安全边界

- 本仓库不含提权利用、漏洞利用、内存补丁、绕过检测或隐藏痕迹代码；
  kernel/ 是上游 KernelSU 公开源码（逐文件与 `lyu323/ksulyu` main 一致）。
- 不内置闭源模块、keybox 或设备指纹；不修改系统分区、不开机自启。
- App 前端零权限、零联网，`su -c` 只用于只读 `id -u` 与用户二次确认后的标准加载/卸载。

## 许可

`kernel/` 与 `uapi/`：GPL-2.0-only（UAPI 头含 Linux-syscall-note），见 `kernel/LICENSE`。
其余（构建脚本、文档、App 前端）：MIT。上游版权与许可声明全部保留。

参考资料（已核对）：KernelSU 官方安装文档、KernelSU-Next 仓库、
susfs4ksu-lkm（`ksud insmod` 用法）、酷安 / GitCode / KernelSU 中文网的 GKI 与 LKM 教程。
