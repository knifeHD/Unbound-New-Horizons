// ============================================================
// 基础/高级充电盒 本体配方（2026-12-18 用户定稿，同日二次改装配机）
//   MBD2 单方块机，COREMOD 注册，归入 UNBOUND-新视野：设备页
//   基础充电盒 new_horizoncore:basic_charger    1 MFE
//   高级充电盒 new_horizoncore:advanced_charger 3 MFE
//
//   装配机配方（用户 2026-12-18 定稿）：
//     · 基础款 → 基础装配机 unbound:assembling，外壳+基础马达×2 + 4 个中型移动电池(空) + LV电路×2
//     · 高级款 → 高级装配机 unbound:advanced_assembling，外壳+高级马达×2 + 4 个大型移动电池(空) + MV电路×2
//     · 两款配方都必须出现电池，数量各 4 个（默认空电状态；装配机按物品 ID 匹配）
//     · 2026-12-18 用户追加：机械臂、电动泵全部删除（基础/高级都不放）
//   注：本两条材料不同，不能走 UB_ASSEMBLY 桥（桥会用同一材料生成双机版本），故手写两条。
// ============================================================

ServerEvents.recipes(event => {
	// 1) 清掉上一版工作台配方（含任何来源的同产物配方）
	event.remove({ output: 'new_horizoncore:basic_charger' })
	event.remove({ output: 'new_horizoncore:advanced_charger' })
	event.remove({ id: 'kubejs:machine_bench/basic_charger' })
	event.remove({ id: 'kubejs:machine_bench/advanced_charger' })

	var SOLDER = 'kubejs:liquid_solder'

	// 2) 基础充电盒 —— 基础装配机：现代外壳 + 基础马达×2 + 中型电池×4 + LV电路×2 + 焊锡20mB
	event.custom({
		type: 'unbound:assembling',
		priority: 0,
		duration: 300,
		inputs: {
			item: [
				{ content: { item: 'kubejs:modern_machine_casing', count: 1 } },   // 现代化机器外壳
				{ content: { item: 'kubejs:basic_electric_motor', count: 2 } },    // 基础电动马达
				{ content: { item: 'new_horizoncore:medium_mobile_battery', count: 4 } }, // 中型移动电池(空) ×4
				{ content: { tag: 'c:circuits/lv', count: 2 } }                   // 基础电路芯片
			],
			fluid: [{ content: { fluid: SOLDER, amount: 20 } }],
			forge_energy: [{ content: 210, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: 'new_horizoncore:basic_charger', count: 1 } }]
		}
	}).id('unbound:assembling/basic_charger')

	// 3) 高级充电盒 —— 高级装配机：高级外壳 + 高级马达×2 + 大型电池×4 + MV电路×2 + 焊锡40mB
	event.custom({
		type: 'unbound:advanced_assembling',
		priority: 0,
		duration: 240,
		inputs: {
			item: [
				{ content: { item: 'kubejs:elite_machine_casing', count: 1 } },    // 高级现代化机器外壳
				{ content: { item: 'kubejs:advanced_electric_motor', count: 2 } }, // 高级电动马达
				{ content: { item: 'new_horizoncore:large_mobile_battery', count: 4 } }, // 大型移动电池(空) ×4
				{ content: { tag: 'c:circuits/mv', count: 2 } }                   // 高级电路芯片
			],
			fluid: [{ content: { fluid: SOLDER, amount: 40 } }],
			forge_energy: [{ content: 320, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: 'new_horizoncore:advanced_charger', count: 1 } }]
		}
	}).id('unbound:advanced_assembling/advanced_charger')

	console.info('[充电盒配方] 基础=基础装配机(外壳+基础马达×2+中型电池×4+LV电路×2)；高级=高级装配机(外壳+高级马达×2+大型电池×4+MV电路×2)；无机械臂/电动泵')
})
