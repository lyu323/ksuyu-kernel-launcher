#!/usr/bin/env python3
"""KSUYU 内核驱动器产物校验（只读，无网络、无执行外部代码）。

校验每份 kernelsu.ko：
  - ELF64 / 可重定位 ET_REL / 机器架构与文件名一致
  - 内置 Aurora 管理器证书哈希与包名（内核 crown_manager 授信依据）
  - 含 vermagic 字符串（KMI 接口标识）
  - 文件大小合理、非空，且 SHA256SUMS.txt 逐条一致
  - 9 KMI × 2 架构 = 18 份齐全
"""
import hashlib
import os
import struct
import sys

EXPECTED_HASH = b"6b5e159bec47c3b9981fa920188f19f9002f7761ff3e0688e889b84d16f861d2"
PACKAGE = b"me.weishu.kernelsu"
KMIS = ["android12-5.10", "android13-5.10", "android13-5.15", "android14-5.15",
        "android14-6.1", "android15-6.6", "android16-6.12",
        "android17-6.18-kg5", "android17-6.18-kg6"]
ARCHES = ["aarch64", "x86_64"]
# ELF e_machine: EM_AARCH64=183, EM_X86_64=62
MACHINE = {"aarch64": 183, "x86_64": 62}
MIN_SIZE, MAX_SIZE = 100_000, 4_000_000


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def main(root: str) -> int:
    names = [f"lkm-{a}-{k}_kernelsu.ko" for k in KMIS for a in ARCHES]
    found = sorted(f for f in os.listdir(root) if f.endswith(".ko"))
    errs = []
    if found != sorted(names):
        missing = set(names) - set(found)
        extra = set(found) - set(names)
        if missing: errs.append("缺失: " + ", ".join(sorted(missing)))
        if extra: errs.append("多余: " + ", ".join(sorted(extra)))
    sums = {}
    for name in sorted(names):
        p = os.path.join(root, name)
        if not os.path.isfile(p):
            continue
        data = open(p, "rb").read()
        sums[name] = sha256(data)
        if not (MIN_SIZE <= len(data) <= MAX_SIZE):
            errs.append(f"{name}: 大小异常 {len(data)}")
        if data[:4] != b"\x7fELF" or data[4] != 2:
            errs.append(f"{name}: 非 ELF64")
            continue
        e_type, e_machine = struct.unpack_from("<HH", data, 16)
        if e_type != 1:
            errs.append(f"{name}: 不是 ET_REL 可重定位模块")
        arch = name.split("-")[1]
        if e_machine != MACHINE.get(arch, -1):
            errs.append(f"{name}: e_machine={e_machine} 与 {arch} 不符")
        if EXPECTED_HASH not in data:
            errs.append(f"{name}: 未内置 Aurora 管理器证书哈希")
        if PACKAGE not in data:
            errs.append(f"{name}: 未内置管理器包名")
        if b"vermagic" not in data:
            errs.append(f"{name}: 无 vermagic 标识")
        print(f"OK  {name:52s} {len(data):>8d} B  {sums[name][:16]}…")
    sumfile = os.path.join(os.path.dirname(root), "SHA256SUMS.txt")
    if os.path.isfile(sumfile):
        declared = {}
        for line in open(sumfile, encoding="utf-8"):
            parts = line.split()
            if len(parts) == 2 and parts[1].endswith(".ko"):
                declared[os.path.basename(parts[1])] = parts[0]
        for n, h in sums.items():
            if declared.get(n) != h:
                errs.append(f"{n}: 与 SHA256SUMS.txt 不一致")
    print(f"\n共 {len(sums)} 份 LKM，校验错误 {len(errs)} 项")
    for e in errs:
        print("  ERR", e)
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "prebuilt/lkm"))
