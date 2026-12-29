// ============================================================
// 现代化多层复合合金材料环 kubejs:composite_alloy_ring —— 补基础/高级冲压机配方
// 2026-12-18 用户指令：原本只有 IE 冲压机配方（1 锭→2 环），
//   现补 MBD2 基础冲压机 + 高级冲压机两条，产出均为 4 个环。
//   保留 IE 冲压机原配方不动（三条并存）。
//   模具用 kubejs:ring_mold，chance:0 不消耗。
// ============================================================

ServerEvents.recipes(event => {
	if (Platform.mods['new_horizoncore'] == null) return

	var INGOT = 'kubejs:composite_alloy_ingot'
	var RING = 'kubejs:composite_alloy_ring'
	var MOLD = 'kubejs:ring_mold'

	// ① 基础冲压机：1 锭 + 环模具 → 环 ×4（40 FE/t × 128t = 6.4 秒；2026-12-20 冲压机工时 ×0.8）
	event.custom({
		type: 'new_horizoncore:basic_pressing',
		priority: 0,
		duration: 128,
		inputs: {
			item: [
				{ content: { item: INGOT, count: 1 } },
				{ content: { item: MOLD, count: 1 }, chance: 0.0 }
			],
			forge_energy: [{ content: 40, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: RING, count: 4 } }]
		}
	}).id('kubejs:composite_alloy/ring_basic_press')

	// ② 高级冲压机：1 锭 + 环模具 → 环 ×4（320 FE/t × 160t = 8 秒；2026-12-20 冲压机工时 ×0.8）
	event.custom({
		type: 'new_horizoncore:advanced_pressing',
		priority: 0,
		duration: 160,
		inputs: {
			item: [
				{ content: { item: INGOT, count: 1 } },
				{ content: { item: MOLD, count: 1 }, chance: 0.0 }
			],
			forge_energy: [{ content: 320, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: RING, count: 4 } }]
		}
	}).id('kubejs:composite_alloy/ring_advanced_press')

	console.info('[复合环冲压] 基础/高级冲压机补配方：1 复合锭 + 环模具 → 环 ×4（IE 冲压原配方保留）')
})
