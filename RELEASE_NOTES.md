# KSUYU 内核启动器 v1.0.0

内核驱动器项目首个正式版：纯 Java、零权限、零联网的只读诊断 + 用户确认式 LKM 加载工具。

- 内核状态 / KMI 推断 / 9 项官方 KMI 矩阵 / `/proc/modules` 只读列表
- `.ko` 只读校验：ELF 头、大小、SHA-256、vermagic
- 用户二次确认后执行标准 `ksud insmod` / `insmod` / `rmmod`；不做静默加载、不开机自启
- 诊断报告、dmesg 末尾、命令输出回显、18 份官方 LKM 清单与直链复制
- 不含提权利用、漏洞利用、绕过检测、隐藏痕迹代码；不修改系统分区；CI 断言「零权限」

刷入或加载前请备份 boot / init_boot 与数据，KMI 以 `uname -r` 为准。
安装管理器不等于获得 root；本 APK 未做真机加载验证。

配套管理器：`https://github.com/lyu323/ksulyu/releases/latest`
