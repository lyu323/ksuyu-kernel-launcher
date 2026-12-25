# KSUYU 内核启动器 v1.1.0

内核驱动器项目第二个正式版：纯 Java、零权限、零联网的只读诊断 + 用户确认式 LKM 加载工具。

- 内核状态 / KMI 推断 / 9 项官方 KMI 矩阵 / `/proc/modules` 只读列表
- `.ko` 只读校验：ELF 头、大小、SHA-256、vermagic
- 用户二次确认后执行标准 `ksud insmod` / `insmod` / `rmmod`；不做静默加载、不开机自启
- 新增：硬件只读自检（CPU/GPU 频率与温度、thermal zone 数、电池温度/功率、内存/负载，纯 sysfs 只读）
- 新增：安全自检（零权限断言、自身签名 SHA-256、加载通道、开机自启/后台/联网状态）与一键复制自检报告
- 新增：复制加载命令（不执行也能拿到标准 insmod 命令）；UI 圆角/内边距/描边统一 22dp
- 诊断报告、dmesg 末尾、命令输出回显、18 份官方 LKM 清单与直链复制
- 不含提权利用、漏洞利用、绕过检测、隐藏痕迹代码；不修改系统分区；CI 断言「零权限」

刷入或加载前请备份 boot / init_boot 与数据，KMI 以 `uname -r` 为准。
安装管理器不等于获得 root；本 APK 未做真机加载验证。

配套管理器：`https://github.com/lyu323/ksulyu/releases/latest`
