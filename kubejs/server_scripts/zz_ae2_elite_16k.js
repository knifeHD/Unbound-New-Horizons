// ============================================================
// AE2 16K ME 存储组件 + 16K 物品/流体/化学品存储元件 —— 改走【精英高端装配机】
// 2026-12-26 用户定稿
//
//   ① 16K ME 存储组件 ae2:cell_component_16k
//        · 运算处理器 (ae2:calculation_processor) → 精英电路芯片 (ltxi:t3_circuit)
//        · 萤石粉 ×4 (#c:dusts/glowstone)          → 718 合金板 ×4 (kubejs:alloy_718_plate)
//        · 3 个 4K 组件 (ae2:cell_component_4k) 与石英玻璃 ×1 保留
//        · 改走精英高端装配机 + 四氟乙烯 20mB（MEK 化学品 unbound:tetrafluoroethylene，
//          走 mek_chemical 通道；不是流体 kubejs:tetrafluoroethylene）
//   ② 16K 物品 / 流体 / 化学品存储元件
//        · 原配方材料全部保留，只把「所有合成配方」改到精英高端装配机：
//            ae2:item_storage_cell_16k        ← 石英玻璃配方 + 外壳+组件配方（两条）
//            ae2:fluid_storage_cell_16k       ← 石英玻璃配方 + 外壳+组件配方（两条）
//            appmek:chemical_storage_cell_16k ← 化学品外壳+组件配方（一条）
//        · 只清工作台配方；AE2 的 storage_cell_upgrade / storage_cell_disassembly
//          （1K/4K→16K→64K/256K 升级、拆解）保持原样不动
//   ③ 16K 合成存储器 ae2:16k_crafting_storage
//        · 原合成单元(ae2:crafting_unit) + 16K组件 的无序配方 → 精英高端装配机
//
//   数值按精英高端标准：功耗 1408 FE/t（352×4）；
//   时长：组件 160t；石英玻璃版元件 100t；外壳+组件版元件 / 16K合成存储器 60t。
//   ⚠ 直接 event.custom 写 unbound:elite_assembling，不经 advanced_assembling，
//     不会被 zzzz_elite_high_bridge.js 再复制一份。
//   ⚠ Rhino：回调里不用 const，统一 var。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var MACHINE = 'unbound:elite_assembling'
	var FE = 1408                                            // 352 × 4（精英高端标准）
	var PLATE718 = 'kubejs:alloy_718_plate'                  // 718 合金板
	var CIRC = 'ltxi:t3_circuit'                             // 精英电路芯片
	var COMP16K = 'ae2:cell_component_16k'                   // 16K ME 存储组件
	var TFE = 'unbound:tetrafluoroethylene'                  // 四氟乙烯（MEK 化学品 → mek_chemical）

	// MBD2 物品输入项：{ content: { item/tag, count } }，inputs.item 直接是这些东西的平铺数组
	function it(id, count) { return { content: { item: id, count: count } } }
	function tg(tag, count) { return { content: { tag: tag, count: count } } }

	// 先清掉旧配方（按 id 精确清 + 按输出清工作台形状/无序配方；
	// 不按 output 全清，避免误伤 storage_cell_upgrade / disassembly）
	var OLD_IDS = [
		'ae2:network/cells/item_storage_components_cell_16k_part',
		'ae2:network/cells/item_storage_cell_16k',
		'ae2:network/cells/item_storage_cell_16k_storage',
		'ae2:network/cells/fluid_storage_cell_16k',
		'ae2:network/cells/fluid_storage_cell_16k_storage',
		'appmek:chemical_storage_cell_16k',
		'ae2:network/crafting/16k_cpu_crafting_storage'
	]
	OLD_IDS.forEach(function (id) { event.remove({ id: id }) })

	var OUTS = ['ae2:cell_component_16k', 'ae2:item_storage_cell_16k', 'ae2:fluid_storage_cell_16k', 'appmek:chemical_storage_cell_16k', 'ae2:16k_crafting_storage']
	OUTS.forEach(function (out) {
		event.remove({ type: 'minecraft:crafting_shaped', output: out })
		event.remove({ type: 'minecraft:crafting_shapeless', output: out })
		event.remove({ type: 'unbound:advanced_assembling', output: out })
		event.remove({ type: 'unbound:elite_assembling', output: out })
	})

	// [id 后缀, 产物, 时长t, [it(...)/tg(...) 平铺数组], 四氟乙烯mB(0=不加)]
	var TABLE = [
		// ① 16K ME 存储组件：718 板×4 + 精英电路芯片×1 + 4K组件×3 + 石英玻璃×1 + 四氟乙烯 20mB
		['ae2_16k_component', COMP16K, 160,
			[it(PLATE718, 4), it(CIRC, 1), it('ae2:cell_component_4k', 3), it('ae2:quartz_glass', 1)], 20],

		// ② 16K 物品存储元件（石英玻璃版）：石英玻璃×2 + 红石×3 + 16K组件×1 + 铁锭×2 + 铜锭×1
		['ae2_16k_item_cell', 'ae2:item_storage_cell_16k', 100,
			[it('ae2:quartz_glass', 2), tg('c:dusts/redstone', 3), it(COMP16K, 1), tg('c:ingots/iron', 2), tg('c:ingots/copper', 1)], 0],

		// ③ 16K 物品存储元件（外壳版）：物品元件外壳×1 + 16K组件×1
		['ae2_16k_item_cell_housing', 'ae2:item_storage_cell_16k', 60,
			[it('ae2:item_cell_housing', 1), it(COMP16K, 1)], 0],

		// ④ 16K 流体存储元件（石英玻璃版）：石英玻璃×2 + 红石×3 + 16K组件×1 + 铜锭×3
		['ae2_16k_fluid_cell', 'ae2:fluid_storage_cell_16k', 100,
			[it('ae2:quartz_glass', 2), tg('c:dusts/redstone', 3), it(COMP16K, 1), tg('c:ingots/copper', 3)], 0],

		// ⑤ 16K 流体存储元件（外壳版）：流体元件外壳×1 + 16K组件×1
		['ae2_16k_fluid_cell_housing', 'ae2:fluid_storage_cell_16k', 60,
			[it('ae2:fluid_cell_housing', 1), it(COMP16K, 1)], 0],

		// ⑥ 16K 化学品存储元件（Applied Mekanistics）：化学品元件外壳×1 + 16K组件×1
		['appmek_16k_chemical_cell', 'appmek:chemical_storage_cell_16k', 60,
			[it('appmek:chemical_cell_housing', 1), it(COMP16K, 1)], 0],

		// ⑦ 16K 合成存储器 ae2:16k_crafting_storage：合成单元×1 + 16K组件×1（原工作台无序配方移植）
		['ae2_16k_crafting_storage', 'ae2:16k_crafting_storage', 60,
			[it('ae2:crafting_unit', 1), it(COMP16K, 1)], 0]
	]

	var done = 0
	var failed = []
	TABLE.forEach(function (row) {
		var rid = row[0], out = row[1], time = row[2], items = row[3], tfe = row[4]
		try {
			var inputs = {
				item: items,
				forge_energy: [{ content: FE, perTick: true }]
			}
			if (tfe > 0) {
				inputs.mek_chemical = [{ content: { chemical: TFE, amount: tfe } }]
			}
			event.custom({
				type: MACHINE,
				duration: time,
				priority: 0,
				inputs: inputs,
				outputs: {
					item: [{ content: { item: out, count: 1 } }]
				}
			}).id(MACHINE + '/' + rid)
			done++
		} catch (e) {
			failed.push(rid + ' :: ' + e)
		}
	})

	console.info('[AE2-16K] 精英高端装配机配方 ' + done + '/' + TABLE.length +
		' 条（16K组件：运算处理器→精英电路芯片、萤石→718合金板×4、+四氟乙烯20mB；' +
		'物品/流体/化学品16K元件全部合成配方 + 16K合成存储器转精英装配机；' + FE + ' FE/t）')
	if (failed.length) console.error('[AE2-16K] 失败：' + failed.join(' | '))
})
