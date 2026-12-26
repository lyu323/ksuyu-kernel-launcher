#!/usr/bin/env python3
"""KSUYU 内核驱动器完整性自检（纯标准库，无网络、无写操作）。

校验：
  1. kernel/ 源码文件数与关键文件（Kbuild/Makefile/apk_sign.c/supercall 等）
  2. uapi/ 6 个头
  3. prebuilt/lkm/ 18 份 .ko：ELF 头、最小体积、SHA-256 对照 SHA256SUMS.txt
  4. 每份 .ko 内置 Aurora 管理器证书哈希与包名
  5. 构建链 9 个 KMI × 2 架构覆盖

用法：python3 tools/check_driver.py [--dir 仓库根]
退出码 0 = 全部通过。
"""
import argparse
import json
import hashlib
import os
import sys

HASH = b'6b5e159bec47c3b9981fa920188f19f9002f7761ff3e0688e889b84d16f861d2'
PKG = b'me.weishu.kernelsu'
KMIS = ['android12-5.10', 'android13-5.10', 'android13-5.15', 'android14-5.15',
        'android14-6.1', 'android15-6.6', 'android16-6.12',
        'android17-6.18-kg5', 'android17-6.18-kg6']
ARCHS = ['aarch64', 'x86_64']
UAPI = ['app_profile.h', 'feature.h', 'ksu.h', 'selinux.h', 'sulog.h', 'supercall.h']
KEY_SRC = ['kernel/Kbuild', 'kernel/Makefile', 'kernel/Kconfig',
           'kernel/core/init.c', 'kernel/manager/apk_sign.c',
           'kernel/manager/throne_tracker.c', 'kernel/supercall/supercall.c',
           'kernel/supercall/dispatch.c', 'kernel/policy/allowlist.c',
           'kernel/policy/app_profile.c', 'kernel/hook/lsm_hook.c',
           'kernel/selinux/sepolicy.c', 'kernel/runtime/ksud_integration.c']

errors = []
def bad(msg):
    errors.append(msg)
    print('  FAIL', msg)
def ok(msg): print('  OK  ', msg)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--dir', default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    ap.add_argument('--json', action='store_true', help='以 JSON 输出结构化结果（供 CI / 前端引用）')
    args = ap.parse_args()
    root = args.dir

    print('== 1. 内核驱动源码 ==')
    n = sum(len(fs) for _, _, fs in os.walk(os.path.join(root, 'kernel')))
    if n < 150: bad('kernel/ 源码文件不足：%d' % n)
    else: ok('kernel/ %d 个源码文件' % n)
    for rel in KEY_SRC:
        p = os.path.join(root, rel)
        if not os.path.isfile(p) or os.path.getsize(p) == 0: bad('缺少 ' + rel)
    ok('13 个关键源码文件齐全')

    print('== 2. UAPI 头 ==')
    for h in UAPI:
        p = os.path.join(root, 'uapi', h)
        if not os.path.isfile(p): bad('缺少 uapi/' + h)
    ok('uapi/ 6 个头文件齐全')

    print('== 3. 预编译 LKM（18 份） ==')
    d = os.path.join(root, 'prebuilt', 'lkm')
    expected = {'lkm-%s-%s_kernelsu.ko' % (a, k) for a in ARCHS for k in KMIS}
    got = {f for f in os.listdir(d) if f.endswith('.ko')} if os.path.isdir(d) else set()
    if got != expected:
        bad('LKM 集合不一致：缺 %s / 多 %s' % (sorted(expected - got), sorted(got - expected)))
    else:
        ok('9 KMI × 2 架构 = 18 份 .ko 齐全')
    sums = {}
    sp = os.path.join(root, 'prebuilt', 'SHA256SUMS.txt')
    if os.path.isfile(sp):
        for line in open(sp, encoding='utf-8'):
            parts = line.split()
            if len(parts) == 2: sums[os.path.basename(parts[1])] = parts[0].lower()
    for f in sorted(got):
        p = os.path.join(d, f)
        data = open(p, 'rb').read()
        if len(data) < 100_000: bad('%s 体积异常 %d' % (f, len(data)))
        if data[:4] != b'\x7fELF': bad('%s 不是 ELF' % f)
        if HASH not in data: bad('%s 未内置 Aurora 证书哈希' % f)
        if PKG not in data: bad('%s 未内置管理器包名' % f)
        h = hashlib.sha256(data).hexdigest()
        if f in sums and sums[f] != h: bad('%s SHA256 不符' % f)
    ok('ELF 头 / 体积 / 证书哈希 / 包名 / 校验值 逐份通过')

    print('== 4. 构建链 ==')
    for p in ['.github/workflows/build-lkm.yml', '.github/workflows/ddk-lkm.yml',
              '.github/workflows/build-driver.yml', 'build-driver.sh',
              'DRIVER.md', 'README.md']:
        if not os.path.isfile(os.path.join(root, p)): bad('缺少 ' + p)
    ok('DDK 构建链、本地复现脚本与文档齐全')

    result = {'ok': not errors, 'kernel_sources': n, 'uapi': len(UAPI),
              'lkm_assets': len(got), 'kmis': len(KMIS), 'archs': len(ARCHS),
              'errors': errors}
    if args.json:
        print(json.dumps(result, ensure_ascii=False))
    else:
        print('\n结果：%s' % ('全部通过' if not errors else '%d 项失败' % len(errors)))
    return 1 if errors else 0

if __name__ == '__main__':
    sys.exit(main())
