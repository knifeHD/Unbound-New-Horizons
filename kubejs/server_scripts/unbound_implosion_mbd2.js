// ============================================================
// 聚爆压缩机（MBD2 版）· 配方迁移（server，/reload 生效）  2026-12-11
//
//   新配方类型 new_horizoncore:implosion_compressor（Java: ImplosionMachine）。
//   【原值保留】—— 工时（duration）与功率（forge_energy perTick）与
//   MMCR 版完全一致。池内仅此 1 条配方（航天级复合合金材料锭）。
//
//   超频规则（Java ImplosionEvents）：1 个电源口正常运行，第 2 个起
//   每多 1 口 = 时长 ×0.5、功率 ×2（总耗电不变），LV/MV 口合并计数。
//
//   ⚠ 原脚本注释写 80 FE/t，但代码 fe_per_tick 实为 180 —— 按用户
//   「保留原来的工作功率」铁律以代码为准迁移 180，注释属历史遗留。
// ============================================================

ServerEvents.recipes(event => {
	const HTR = 'new_horizoncore:implosion_compressor'
	const IN = (item, count) => ({ content: { item: item, count: count || 1 } })
	const OUT = (item, count) => ({ content: { item: item, count: count || 1 } })

	// ---------- 池内唯一配方：航天级复合合金材料锭 ----------
	//   工业TNT×3 + 强化黑曜石锭 + 高强度铁合金锭 + 板岩钢锭
	//   → 航天级复合合金材料锭 ×1（400t = 20 秒 / 180 FE/t，原值）
	event.custom({
		type: HTR,
		priority: 0,
		duration: 400,
		inputs: {
			item: [
				IN('unbound:industrial_tnt', 3),
				IN('mekanism:ingot_refined_obsidian', 1),
				IN('enderio_evolution:construction_alloy_ingot', 1),
				IN('ltxi:slatesteel_ingot', 1)
			],
			forge_energy: [{ content: 180, perTick: true }]
		},
		outputs: { item: [OUT('kubejs:aerospace_composite_ingot', 1)] }
	}).id('new_horizoncore:implosion_compressor/aerospace_composite_ingot')

	console.info('[聚爆-MBD2] 1 条配方已注册（400t / 180FE/t 原值；第 2 电源口起超频 ×2 速度 ×2 功率/口）')

	// ---------- 主控合成（2026-12-25 用户定稿：改为高级装配机） ----------
	//   原工作台 3×3 配方删除；材料按 1:1 替换：
	//     复合材料板×4 + 导线×2 + 工业TNT×1 + 高级电动活塞×1 + 高级电路芯片(#c:circuits/mv)×1
	//   + 液态焊锡 60mB；高级装配机标准功率 352 FE/t，工时 240t（12 秒）。
	event.remove({ id: 'new_horizoncore:implosion_compressor/controller' })
	event.remove({ type: 'minecraft:crafting_shaped', output: 'new_horizoncore:implosion_compressor' })
	event.remove({ type: 'minecraft:crafting_shapeless', output: 'new_horizoncore:implosion_compressor' })
	event.custom({
		type: 'unbound:advanced_assembling',
		priority: 0,
		duration: 240,
		inputs: {
			item: [
				{ content: { item: 'kubejs:composite_alloy_plate', count: 4 } },
				{ content: { item: 'unbound:wiring', count: 2 } },
				{ content: { item: 'unbound:industrial_tnt', count: 1 } },
				{ content: { item: 'kubejs:advanced_electric_piston', count: 1 } },
				{ content: { tag: 'c:circuits/mv', count: 1 } }
			],
			fluid: [
				{ content: { fluid: 'kubejs:liquid_solder', amount: 60 } }
			],
			forge_energy: [{ content: 352, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: 'new_horizoncore:implosion_compressor', count: 1 } }]
		}
	}).id('unbound:advanced_assembling/implosion_compressor')
	console.info('[聚爆-MBD2] 主控合成改高级装配机：复合材料板×4 + 导线×2 + 工业TNT + 高级电动活塞 + 高级电路芯片 + 焊锡60mB（240t/352FE/t）')
})
