# -*- coding: utf-8 -*-
"""世界生成 / 注册表引用校验器（打包前强制门禁）

事故背景：
  - 0.2.4.1：indicator 配置用了不存在的 feature type `minecraft:block`
  - 0.2.4.2：indicator 配置用了不存在的方块 `unbound:rose_crust`
两次都是"JSON 语法合法 + 内部引用完整"，但注册表 ID 不存在，导致游戏加载数据包直接崩。
本脚本把"ID 必须真实存在"做成可执行检查，打包前必须通过（返回码 0）。

校验项：
1. kubejs/data 与 kubejs/assets 下所有 JSON 语法
2. configured_feature 的 type 必须是已知合法 feature 类型
3. configured_feature 引用的方块 ID 必须存在
4. configured_feature 的 tag_match tag 必须存在
5. placed_feature -> configured_feature 引用完整
6. biome_modifier -> placed_feature 引用完整

用法：python validate_worldgen.py [--inst <实例目录>]
"""
import os, sys, json, glob, zipfile, re, io

DEFAULT_INST = 'F:/Unbound/.minecraft/versions/1.21.1-NeoForge_21.1.267'

# 合法 feature 类型（原版注册名，本项目实际使用 + 常见类型）
FEATURE_TYPES = {
    'minecraft:ore', 'minecraft:simple_block', 'minecraft:random_patch',
    'minecraft:block_column', 'minecraft:random_selector', 'minecraft:flower',
    'minecraft:disk', 'minecraft:lake', 'minecraft:tree', 'minecraft:vegetation_patch',
}


def _is_active_jar(name):
    n = name.lower()
    if '.bak' in n or '.old' in n or n.endswith('.tmp') or n.endswith('.disabled'):
        return False
    return n.endswith('.jar')


def build_index(inst):
    """返回 (blocks:set[str], tags:set[str], cls_names:set[str])"""
    blocks, tags, cls_names = set(), set(), set()
    jars = []
    # 版本 jar（原版 asset/data）
    for j in glob.glob(os.path.join(inst, '*.jar')):
        jars.append(j)
    for j in glob.glob(os.path.join(inst, 'mods', '*.jar')):
        if _is_active_jar(os.path.basename(j)):
            jars.append(j)
    def scan_zip(z, depth=0):
        """扫描一个 jar（含 META-INF/jarjar 内嵌包）的 blockstates / tags / lang / 注册类名。
        2026-12-26：UNBOUND 的方块资源真实位置在 jarjar/unbound_pack.jar 里，
        只扫外层 jar 会把 unbound:olivine_ore 等原生方块误报为不存在。"""
        names = z.namelist()
        for n in names:
            m = re.match(r'assets/([^/]+)/blockstates/(.+)\.json$', n)
            if m:
                blocks.add(m.group(1) + ':' + m.group(2))
            m = re.match(r'data/([^/]+)/tags/blocks?/(.+)\.json$', n)
            if m:
                tags.add(m.group(1) + ':' + m.group(2))
            m = re.match(r'assets/([^/]+)/lang/[a-z_]+\.json$', n)
            if m:
                try:
                    d = json.loads(z.read(n).decode('utf-8'))
                except Exception:
                    continue
                pre = 'block.' + m.group(1) + '.'
                for k in d:
                    if k.startswith(pre):
                        blocks.add(m.group(1) + ':' + k[len(pre):])
        # 注册类兜底（unbound 的方块资源不在常规 assets 里，名字只出现在代码类中）
        if any(x.startswith('me/moltea/unbound') for x in names):
            for n in names:
                if n.endswith('.class'):
                    try:
                        d = z.read(n)
                    except Exception:
                        continue
                    for m in re.finditer(rb'[a-z][a-z0-9_]{2,40}', d):
                        cls_names.add(m.group().decode())
        # 内嵌 jarjar 包（UNBOUND 的 assets/data 与内层类全在这里）
        if depth < 2:
            for n in names:
                if n.startswith('META-INF/jarjar/') and n.endswith('.jar'):
                    try:
                        inner = zipfile.ZipFile(io.BytesIO(z.read(n)))
                    except Exception:
                        continue
                    scan_zip(inner, depth + 1)

    for j in jars:
        try:
            z = zipfile.ZipFile(j)
        except Exception:
            continue
        scan_zip(z)

    # 本地 KubeJS 资源/标签
    kube = os.path.join(inst, 'kubejs')
    for p in glob.glob(os.path.join(kube, 'assets', '*', 'blockstates', '*.json')):
        ns = p.replace('\\', '/').split('/')[-3]
        blocks.add(ns + ':' + os.path.basename(p)[:-5])
    for p in glob.glob(os.path.join(kube, 'data', '*', 'tags', 'block*', '*.json')):
        parts = p.replace('\\', '/').split('/')
        i = parts.index('tags')
        ns = parts[i - 2]
        tags.add(ns + ':' + '/'.join(parts[i + 1:])[:-5])
    return blocks, tags, cls_names


def validate(inst=DEFAULT_INST, verbose=True):
    errors = []
    cf_dir = os.path.join(inst, 'kubejs', 'data', 'kubejs', 'worldgen', 'configured_feature')
    pf_dir = os.path.join(inst, 'kubejs', 'data', 'kubejs', 'worldgen', 'placed_feature')
    bm_dir = os.path.join(inst, 'kubejs', 'data', 'kubejs', 'neoforge', 'biome_modifier')

    # 1) JSON 语法
    for base, dirs in ((os.path.join(inst, 'kubejs', 'data'), 0),
                       (os.path.join(inst, 'kubejs', 'assets'), 0)):
        for dp, _, fs in os.walk(base):
            if '/bak' in dp.replace('\\', '/') or '_bak' in dp:
                continue
            for fn in fs:
                if not fn.endswith('.json') or '.bak' in fn or 'bak_' in fn:
                    continue
                p = os.path.join(dp, fn)
                try:
                    json.load(open(p, encoding='utf-8'))
                except Exception as e:
                    errors.append('JSON 解析失败: %s (%s)' % (os.path.relpath(p, inst), e))

    blocks, tags, cls_names = build_index(inst)

    def block_ok(bid):
        if bid in blocks:
            return True
        ns, _, name = bid.partition(':')
        if ns == 'unbound' and name in cls_names:
            return True
        return False

    cf_ids = set()
    for p in glob.glob(os.path.join(cf_dir, '*.json')):
        b = os.path.basename(p)[:-5]
        cf_ids.add('kubejs:' + b)
        try:
            d = json.load(open(p, encoding='utf-8'))
        except Exception:
            continue
        t = d.get('type')
        if t not in FEATURE_TYPES:
            errors.append('非法 feature type: %s -> %r' % (b, t))
        used_blocks, used_tags = set(), set()

        def walk(o):
            if isinstance(o, dict):
                if isinstance(o.get('Name'), str):
                    used_blocks.add(o['Name'])
                if o.get('predicate_type') == 'minecraft:block_match' and o.get('block'):
                    used_blocks.add(o['block'])
                if o.get('predicate_type') == 'minecraft:tag_match' and o.get('tag'):
                    used_tags.add(o['tag'])
                for v in o.values():
                    walk(v)
            elif isinstance(o, list):
                for v in o:
                    walk(v)
        walk(d)
        for b2 in sorted(used_blocks):
            if ':' not in b2:
                errors.append('%s: 方块 ID 缺命名空间 %r' % (b, b2))
            elif not block_ok(b2):
                errors.append('%s: 引用了不存在的方块 %s' % (b, b2))
        for tg in sorted(used_tags):
            if '#' in tg:
                errors.append('%s: tag 不应带 # 前缀 %r' % (b, tg))
            elif tg not in tags:
                errors.append('%s: 引用了不存在的方块标签 %s' % (b, tg))

    pf_ids = set()
    for p in glob.glob(os.path.join(pf_dir, '*.json')):
        b = os.path.basename(p)[:-5]
        pf_ids.add('kubejs:' + b)
        try:
            d = json.load(open(p, encoding='utf-8'))
        except Exception:
            continue
        f = d.get('feature')
        if not isinstance(f, str) or ':' not in f:
            errors.append('%s: feature 字段非法 %r' % (b, f))
        elif f.startswith('kubejs:') and f not in cf_ids:
            errors.append('%s: 引用的 configured_feature 不存在 %s' % (b, f))

    for p in glob.glob(os.path.join(bm_dir, '*.json')):
        b = os.path.basename(p)[:-5]
        try:
            d = json.load(open(p, encoding='utf-8'))
        except Exception:
            continue
        for f in d.get('features', []) or []:
            if isinstance(f, str) and f.startswith('kubejs:') and f not in pf_ids:
                errors.append('biome_modifier/%s: 引用的 placed_feature 不存在 %s' % (b, f))

    if verbose:
        print('configured_feature =', len(cf_ids), '| placed_feature =', len(pf_ids))
        print('方块索引 =', len(blocks), '| 注册类名 =', len(cls_names), '| 标签 =', len(tags))
        if errors:
            print('\n[校验失败] %d 项:' % len(errors))
            for e in errors[:80]:
                print('  -', e)
        else:
            print('\n[校验通过] 无注册表/引用错误')
    return errors


if __name__ == '__main__':
    inst = DEFAULT_INST
    if '--inst' in sys.argv:
        inst = sys.argv[sys.argv.index('--inst') + 1]
    errs = validate(inst)
    sys.exit(1 if errs else 0)
