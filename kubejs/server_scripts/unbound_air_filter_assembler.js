// ============================================================
// 空气滤网 unbound:air_filter（2026-12-18 用户定稿）
//   · 删除全部工作台配方（jar 原版 2 条：air_filter / air_filter_from_dust_sieve）
//   · 改为装配机配方：4 航天复合材料板 + 2 尼龙布 + 4 橡胶片 + 液态焊锡 10mB
//     —— 基础装配机 unbound:assembling 与高级装配机 unbound:advanced_assembling 各注册一条
//   · 材料：航天复合材料板 = kubejs:composite_alloy_plate（现代化多层复合合金材料板）
//   · 产出 ×1（用户未指定数量，按 1 处理）；工时 200t / 32 FE·t（基础惯例）
// ============================================================
ServerEvents.recipes(event => {
	// 1) 工作台配方全删（含原版两条 + 任何来源）
	event.remove({ type: 'minecraft:crafting_shaped', output: 'unbound:air_filter' })
	event.remove({ type: 'minecraft:crafting_shapeless', output: 'unbound:air_filter' })
	event.remove({ output: 'unbound:air_filter' })

	var itemIn = [
		{ content: { item: 'kubejs:composite_alloy_plate', count: 4 } },
		{ content: { item: 'kubejs:nylon_cloth', count: 2 } },
		{ content: { item: 'kubejs:rubber_sheet', count: 4 } }
	]
	var fluidIn = [{ content: { fluid: 'kubejs:liquid_solder', amount: 10 } }]
	var out = { item: [{ content: { item: 'unbound:air_filter', count: 1 } }] }

	// 2) 基础装配机
	global.UB_ASSEMBLY(event, {
		type: 'unbound:assembling',
		duration: 200,
		priority: 0,
		inputs: { item: itemIn, fluid: fluidIn, forge_energy: [{ content: 32, perTick: true }] },
		outputs: out
	}, 'unbound:assembling/air_filter')

	// 3) 高级装配机由 UB_ASSEMBLY 自动镜像注册（同材料、同产出、id 同名；
	//    2026-12-20 去重：原先又手写了一条 advanced_assembling/air_filter 互相覆盖）
	//    ⚠ 材料含 kubejs:composite_alloy_plate（高精度标记）→ 基础 231 FE/t、高级 352 FE/t，工时 200→180t

	console.info('[空气滤网] 工作台配方已删；基础/高级装配机（经 UB_ASSEMBLY 镜像）：航天复合板4 + 尼龙布2 + 橡胶片4 + 焊锡10mB → 1')
})
