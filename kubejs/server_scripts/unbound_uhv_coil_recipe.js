// ============================================================
// 超高压线圈 · 新增配方（server，/reload 热更新）
//   2026-12-20 用户更正：IE 原版「中压线圈」immersiveengineering:wirecoil_electrum
//   的制作配方（工作台 4 线 + 1 木棍 → 4 个）此前被误删，现已恢复，不再 remove；
//   连带 immersiveengineering:crafting/coil_mv 与 powerpack_tesla 也不再断链。
//   2026-12-06 用户拍板：
//     超高压线圈 kubejs:uhv_coil 走【基础装配机 unbound:assembling】：
//        琥珀金线×4 + 铝线×2 + 钛棒×1 → 1 个（120t / 32FE·t）
//        2026-12-13 用户定稿：琥珀金锭 → 琥珀金线（wire_electrum）
//
//   ⚠ 超高压线圈是 startup 注册的新物品（kubejs:uhv_coil），
//     必须【完整重启】后才存在；在此之前本条 event.custom 会报 unknown item，
//     重启后 /reload 一次即生效。
//   ⚠ 2026-12-20：IE 中压线圈配方已保留（原版 immersiveengineering:crafting/wirecoil_electrum），
//     不再删除，下面 ① 的 remove 已移除。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null || Platform.mods['immersiveengineering'] == null) return

	// ---------------- ① IE 中压线圈：保留原版配方（2026-12-20 恢复，勿再删） ----------------

	// ---------------- ② 超高压线圈 · 基础装配机 ----------------
	event.remove({ output: 'kubejs:uhv_coil' })
	global.UB_ASSEMBLY(event, {
		type: 'unbound:assembling',
		duration: 120,
		priority: 0,
		inputs: {
			item: [
				{ content: { item: 'immersiveengineering:wire_electrum', count: 4 } },
				{ content: { item: 'immersiveengineering:wire_aluminum', count: 2 } },
				{ content: { item: 'kubejs:titanium_rod', count: 1 } }
			],
			forge_energy: [{ content: 32, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: 'kubejs:uhv_coil', count: 1 } }]
		}
	}, 'unbound:assembling/uhv_coil')
	console.info('[超高压线圈] 基础装配机：琥珀金线×4 + 铝线×2 + 钛棒×1 → 1 个（120t / 32FE·t）')
})
