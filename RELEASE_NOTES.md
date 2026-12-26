# KSUYU 内核驱动器 v2.1.0 · 完整版

这一版把项目主体从「启动器 App」修正为**完整的内核驱动器项目**：
真正跑在内核里的驱动是 `kernel/` 源码编译出的 `kernelsu.ko`（LKM），
App 只是配套的只读诊断与用户确认式加载前端。

## v2.2.0 新增

- 状态卡新增「推荐 LKM」行：按 `uname -r` 推断的 KMI + ABI 直接给出对应资产名，
  「复制加载命令」一键生成 `adb push` + `ksud insmod` 标准命令（KMI 不在矩阵时给核对提示）
- 卡片圆角统一 22dp，与 KSUYU 玻璃视觉一致；安全自检报告补完整性门禁结论
- `tools/check_driver.py` 新增 `--json` 结构化输出，供 CI / 前端引用

## v2.1.0 新增

- `scripts/verify_driver.py`：逐份校验 ELF64 / ET_REL / e_machine、内置证书哈希与包名、
  vermagic、大小、`SHA256SUMS.txt` 一致性，确认 9 KMI × 2 架构齐全；已接入 CI collect 门禁
- `Diagnostics.java` 硬件自检新增「内核驱动」行：只读 `/proc/modules` 判断 `kernelsu` 是否已加载（Live）
- `DRIVER.md` 新增「临时 root 与完整授信（三态）」「产物校验」两章，与管理器和桌面挂件同源
- App 前端 versionCode 1210，固定证书不变，可直接覆盖 v2.0.0

## v2.2.0 新增

- 状态卡新增「推荐 LKM」行：按 `uname -r` 推断的 KMI + ABI 直接给出对应资产名，
  「复制加载命令」一键生成 `adb push` + `ksud insmod` 标准命令（KMI 不在矩阵时给核对提示）
- 卡片圆角统一 22dp，与 KSUYU 玻璃视觉一致；安全自检报告补完整性门禁结论
- `tools/check_driver.py` 新增 `--json` 结构化输出，供 CI / 前端引用

## v2.1.0 新增

- `tools/check_driver.py` 完整性自检（纯标准库、只读）：kernel 源码数与 13 个关键文件、
  uapi 6 头、18 份 .ko 的 ELF 头 / 最小体积 / SHA-256 / 内置证书哈希 / 管理器包名 /
  9 KMI × 2 架构覆盖、构建链与文档；CI `collect` 在发布前强制执行，失败即阻断
- `prebuilt/SHA256SUMS.txt`：18 份预编译 LKM 校验值
- `DRIVER.md` 新增「完整性自检」章节；App 前端安全自检卡展示驱动源码与 LKM 规模

## 仓库现在有什么

- `kernel/`：**162 个内核驱动源码文件**（Kbuild / Makefile / Kconfig、core、hook 三架构、
  selinux、supercall、allowlist、app_profile、feature、sulog、infra、manager 证书校验、
  preinit runner），与 `lyu323/ksulyu` main 逐文件一致
- `uapi/`：6 个 UAPI 头（GPL-2.0-only）
- `.github/workflows/build-lkm.yml` + `ddk-lkm.yml` + `build-driver.yml`：
  官方 DDK 容器矩阵，9 KMI × 2 架构 = 18 份 .ko，编译后校验每份都内置 Aurora 证书哈希
- `build-driver.sh`：本地 Docker 复现脚本
- `prebuilt/lkm/`：已验证的 18 份匹配证书 LKM（本 Release 资产同源）
- `src/` + `build.sh`：配套 App 前端（纯 Java、零权限、零联网），本版更名「内核驱动器」，
  硬/软件自检、KMI 矩阵、`.ko` 校验与二次确认加载全部保留
- `DRIVER.md`：架构、KMI 对照、证书授信、加载/卸载与风险须知

授信参数与管理器固定证书一致：
`KSU_EXPECTED_SIZE=0x0351`、
`KSU_EXPECTED_HASH=6b5e159bec47c3b9981fa920188f19f9002f7761ff3e0688e889b84d16f861d2`。

## 资产

- `KernelDriver-v2.2.0.apk`：配套诊断/加载前端（versionCode 1220，固定证书，可覆盖 v2.1.0）
- 18 份 `lkm-<aarch64|x86_64>-<KMI>_kernelsu.ko`：完整内核驱动产物
- `SHA256SUMS.txt`：全部资产校验值

## 安全边界

不含提权利用、漏洞利用、内存补丁、绕过检测或隐藏痕迹代码；不内置闭源模块或 keybox；
不修改系统分区、不开机自启。App 零权限零联网，`su -c` 只用于只读 `id -u` 与
用户二次确认后的标准 `ksud insmod` / `insmod` / `rmmod`。

KMI 以 `uname -r` 为准，刷/加载前备份 boot / init_boot 与数据；未做真机加载验证。
