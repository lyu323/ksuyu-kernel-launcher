# 内核驱动器：架构、KMI 与授信

## 1. 「驱动器」到底是哪一层

```
桌面 → 管理器 APK (me.weishu.kernelsu)  ── supercall / ioctl ──►  kernelsu.ko（内核驱动，LKM）
                                                                   ├─ su / allowlist / UID policy
                                                                   ├─ App Profile（SELinux 域、能力、挂载）
                                                                   ├─ 模块与特性（umount / sulog / adb_root…）
                                                                   └─ manager 证书校验（crown_manager）
      ksud / ksuinit（用户态配套：模块系统、镜像修补、早期加载）
```

普通 App 只能读有限 sysfs；`kernelsu.ko` 加载进内核空间后才能实现 root 授权。
**装 App ≠ 获得 root**，必须加载匹配的内核驱动。

## 2. 证书授信（为什么自签管理器不显示超级用户）

`kernel/manager/apk_sign.c` 用编进模块的 `KSU_EXPECTED_SIZE` / `KSU_EXPECTED_HASH`
校验管理器 APK v2 签名证书，匹配才 `crown_manager()` 授信。
本仓库构建链写入的是 Aurora 固定证书：

```
KSU_EXPECTED_SIZE = 0x0351
KSU_EXPECTED_HASH = 6b5e159bec47c3b9981fa920188f19f9002f7761ff3e0688e889b84d16f861d2
```

官方上游管理器是另一张证书，所以官方 .ko 不认 KSUYU；
KSUYU 的 .ko 也不认官方管理器。必须「同证书管理器 + 同证书 LKM」成对使用。

## 3. 官方 KMI 矩阵（9 × 2 = 18 份）

| 内核 | KMI | 架构 |
|---|---|---|
| 5.10 | android12-5.10 | aarch64 / x86_64 |
| 5.10 | android13-5.10 | aarch64 / x86_64 |
| 5.15 | android13-5.15 | aarch64 / x86_64 |
| 5.15 | android14-5.15 | aarch64 / x86_64 |
| 6.1 | android14-6.1 | aarch64 / x86_64 |
| 6.6 | android15-6.6 | aarch64 / x86_64 |
| 6.12 | android16-6.12 | aarch64 / x86_64 |
| 6.18 | android17-6.18-kg5 | aarch64 / x86_64 |
| 6.18 | android17-6.18-kg6 | aarch64 / x86_64 |

资产名：`lkm-<aarch64|x86_64>-<KMI>_kernelsu.ko`。
`android17-6.18` 按内核构建代际拆成 kg5 / kg6，单看 `uname -r` 无法区分，
需按内核构建后缀确认（新框架 UI 会给候选提示）。

**匹配规则**：以 `uname -r`（`cat /proc/sys/kernel/osrelease`）为准；
SubLevel 不属于 KMI（`5.10.101` 与 `5.10.137` KMI 相同）；
内核版本与 Android 系统版本不一定一致（升级 Android 一般不换内核）。
不匹配可能直接卡开机。

## 4. 加载与卸载（标准命令）

```bash
# 推送到设备（示例 KMI）
adb push lkm-aarch64-android12-5.10_kernelsu.ko /data/local/tmp/kernelsu.ko

# root 环境加载（KernelSU 官方 / 社区公开用法）
adb shell su -c "ksud insmod /data/local/tmp/kernelsu.ko"
# 或
adb shell su -c "insmod /data/local/tmp/kernelsu.ko"

# 卸载（会立即失去 root）
adb shell su -c "rmmod kernelsu"
```

持久化安装由 `ksud` 修补 boot / init_boot 的 ramdisk 完成（LKM 模式不替换内核本身）；
本仓库的 App 前端只在用户点击并二次确认后执行一次加载，不做开机自启、不写系统分区。

## 5. 风险须知

- 刷入或加载前**备份 boot / init_boot 与数据**，保留原厂固件以便还原
- 安全补丁级与防回滚：更旧的补丁级内核可能无法开机
- Samsung Knox / KDP、联发科 Android 15+ 等平台对 LKM 加载有额外限制
- 加载驱动不等于任何 App 都检测不到 root；隐藏环境属模块/内核特性层，需自行配置

## 6. 核验方式

- `grep kernelsu /proc/modules`：确认驱动已加载（Live）
- 管理器首页显示「工作中」、诊断报告 `KernelSU: installed`：确认授信成功
- `sha256sum lkm-*.ko` 对照 `SHA256SUMS.txt`
- `grep -q 6b5e159b… lkm-*.ko`：确认内置的是 Aurora 管理器证书哈希

## 7. 临时 root 与完整授信（三态）

| 状态 | 判定 | 表现 |
|---|---|---|
| 未获取 root | `su id -u` 非 0，且内核未授信 | 挂件提示「未获取 root · 装管理器不等于获得 root」 |
| 临时 root | `su id -u == 0`，但 `Natives.isFullFeatured()` 为假 | 挂件显示「临时 root · 有 su 但内核未授信」；超级用户/模块列表常为空 |
| KSU 完整授信 | `isManager && kernelUAPIVersion == managerUAPIVersion && rootAvailable()` | 「KSU 工作中 · 管理器已授信」，模块/App Profile/授权弹窗可用 |

「临时」典型来源：越狱/提权模式加载自定义 LKM，或 root 由别的方案提供。
内核 `is_manager_apk()` 按编译进驱动的 `KSU_EXPECTED_HASH` 校管理器证书，
证书不匹配就不会 `crown_manager()`，所以有 su 也不等于 KSU 授信。
管理器新增的「驱动与授信状态」卡把这三态与内核 UAPI、授信结果、超级用户数
直接摆到首页；桌面挂件与它同源，1s 实时刷新（前台）/ 60s 兜底（后台）。

## 8. 产物校验

`scripts/verify_driver.py` 逐份检查 ELF64 / ET_REL / e_machine、内置证书哈希与包名、
vermagic、大小与 `SHA256SUMS.txt` 一致性，并确认 9 KMI × 2 架构 = 18 份齐全。
本地：`python3 scripts/verify_driver.py prebuilt/lkm`；CI 在 `Build Complete Kernel Driver`
的 collect 步骤中运行，不通过则发布失败。

## 7. 完整性自检（CI 门禁）

`tools/check_driver.py` 用纯标准库做只读校验，CI 的 `collect` job 在发布前强制执行：

```bash
python3 tools/check_driver.py
```

覆盖范围：`kernel/` 源码文件数与 13 个关键源码、`uapi/` 6 头、
18 份 `.ko` 的 ELF 头 / 最小体积 / SHA-256 / 内置证书哈希 / 管理器包名 /
9 KMI × 2 架构覆盖、以及构建链与文档齐全。任一不符直接让发布失败。

预编译资产校验值见 `prebuilt/SHA256SUMS.txt`，Release 内的 `SHA256SUMS.txt` 同源。

## 8. v2.2.0 前端：推荐 LKM 与加载命令

状态卡按 `uname -r` 推断的 KMI 与设备 ABI 给出「推荐 LKM」资产名，
「复制加载命令」生成的标准命令（示例 KMI `android12-5.10`）：

```bash
adb push lkm-aarch64-android12-5.10_kernelsu.ko /data/local/tmp/kernelsu.ko
adb shell su -c "ksud insmod /data/local/tmp/kernelsu.ko"
```

KMI 不在官方矩阵时不生成命令，提示先核对 `uname -r`。
自检脚本支持 `python3 tools/check_driver.py --json` 输出结构化结果。
