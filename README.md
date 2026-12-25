# KSUYU 内核启动器 · 内核驱动器

一个**纯 Java、零权限、零联网**的 Android 内核驱动诊断与 LKM 加载工具。
属于 KSUYU 生态的独立新项目，与 `lyu323/ksulyu`（管理器）分开维护。

> 设计约束：不含提权利用、漏洞利用、内存补丁、绕过检测、隐藏痕迹或任何恶意代码；
> 不修改 boot / init_boot / 系统分区；不后台常驻、不接收开机广播、不上传任何数据。

## 功能

| 模块 | 内容 |
|---|---|
| 硬件只读自检 | CPU/GPU 频率与温度、thermal zone 数、电池温度/功率、内存与负载，纯 sysfs 只读 |
| 安全自检 | 零权限断言、自身签名 SHA-256、加载通道、开机自启/后台/联网状态、复制自检报告 |
| 内核状态 | `/proc/sys/kernel/osrelease`、`/proc/version`、ABI、Android 版本、安全补丁、SELinux、root 状态；推断官方 KMI |
| 已加载模块 | 只读 `/proc/modules`，标出 Live 与 KSU / SuSFS 相关驱动 |
| KMI 矩阵 | 官方 9 个 KMI（含 6.18 kg5/kg6），命中高亮，点击复制对应 LKM 资产名与直链 |
| 驱动校验 | 系统文件选择器选 `.ko`，只读计算 ELF 头、大小、SHA-256 与 vermagic 字符串 |
| 命令复制 | 复制标准 `ksud insmod` / `insmod` 命令，不执行也能取用 |
| 驱动加载 | **用户手动点击 + 二次确认**后执行标准 `ksud insmod` / `insmod` / `rmmod`（官方文档与社区公开用法） |
| 诊断日志 | 只读 `dmesg` 末尾、复制纯文本诊断报告、命令输出回显 |
| 官方资产 | 打开 `lyu323/ksulyu` 最新 Release、复制全部 18 份 LKM 清单 |

## 安全边界（写进源码注释，便于审计）

- Manifest 无任何 `uses-permission`，CI 里有断言检查；
- 所有 `/proc`、`/sys`、`getprop`、`dmesg` 读取都是只读；
- `su -c` 只出现在两处：只读的 `id -u` 检测，以及用户二次确认后的加载/卸载；
- 路径参数做字符白名单处理，不拼接额外命令；
- `.ko` 只通过系统文件选择器读取，不写入任何路径；
- 不做开机自启、不加载外部代码、不使用反射调用隐藏 API。

## 风险须知

KMI 必须与设备实际内核接口一致，内核版本中的 SubLevel 不属于 KMI；内核版本与
Android 版本不一定一致，请以 `uname -r` 为准。加载不匹配的驱动可能导致无法开机，
操作前请备份 `boot` / `init_boot` 与数据。上游官方文档：
https://kernelsu.org/zh_CN/guide/installation

参考资料（已核对）：KernelSU 官方安装文档、KernelSU-Next 仓库、
susfs4ksu-lkm（ksud insmod 用法）、酷安/GitCode/中文网的 GKI 与 LKM 教程。

## 构建

```bash
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk17
sdkmanager --install "platforms;android-34" "build-tools;34.0.0"
bash build.sh
# 产物：out/KernelLauncher-v1.1.0.apk
```

CI 里由 `.github/workflows/build.yml` 用同一脚本构建，并校验证书与「零权限」断言。
仓库 `signing/launcher.jks.b64` 是**公开的固定测试密钥**（仅用于发布链一致性，
不用于任何安全敏感用途）：CI 与本地都会解码它签名，因此各版本同证书、可直接覆盖安装。
`v1.0.0` 是最早的一次性 CI 密钥版本，升级到 `v1.1.0+` 需先卸载一次；之后无需再卸载。

## 许可

MIT。内核与 LKM 资产本身遵循各自上游许可；本仓库不分发任何内核二进制。
