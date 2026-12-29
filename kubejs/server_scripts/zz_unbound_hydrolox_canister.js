// ============================================================
// 氢氧燃料产线 + 火箭燃料加注器配方（2026-12-22 用户定稿）
//
// 产线（MV 高级机器 + 化学反应釜）：
//   ① 高级电解分离器（new_horizoncore:advanced_electrolyzer，MV 高级机器）：
//        水 1000 mB → 氢 1000 mB (ltxi:hydrogen) + 氧 500 mB (ltxi:oxygen)
//        （已有配方 unbound_advanced_electrolyzer_recipe.js · ltx_water_electrolyzing 保留）
//   ② 初代火箭燃料合成机（new_horizoncore:early_rocket_fuel_synthesizer，
//      配方类型 new_horizoncore:rocket_fuel_synthesis；2026-12-25 从化学反应釜移植）：
//        液氢 750 mB(流体) + 液氧 250 mB(流体) → 氢氧燃料 1000 mB(流体, kubejs:hydrolox)
//        体积比 3:1 对应质量比约 5.4:1（75% 液氢 ×71 kg/m³ = 53.25 kg，
//        25% 液氧 ×1141 kg/m³ = 285.25 kg → LOX:LH2 ≈ 5.36:1，贴近 J-2/RL-10 的 5.5:1）。
//        200 t / 210 FE/t；固定编程电路 #2（见 CircuitAssignments.pinnedOf）。
//
// 火箭燃料加注器：
//   工作台合成空加注器：船体板×4 + 强化合金(MEK)×4 + 高级流体储罐(MEK)×1
//   （2026-12-25 用户改定：原燃料箱 unbound:fuel_tank → MEK 高级流体储罐，四角空位填 MEK 强化合金）；
//   在基础/高级灌装机中装入「煤油(RP-1)」或「氢氧燃料」（由灌装机 trait 判定，最多 30 B）。
// ============================================================
ServerEvents.recipes(event => {
	// ① 液氢 + 液氧 → 氢氧燃料（初代火箭燃料合成机；体积比 3:1 ≈ 质量比 5.4:1；电路 #2）
	event.remove({ id: 'kubejs:chem_reactor/hydrolox_from_lh2_lox' })
	event.custom({
		type: 'new_horizoncore:rocket_fuel_synthesis',
		priority: 0,
		duration: 200,
		inputs: {
			fluid: [
				{ content: { fluid: 'ltxi:hydrogen', amount: 750 } },
				{ content: { fluid: 'ltxi:oxygen', amount: 250 } }
			],
			forge_energy: [
				{ content: 210, perTick: true }
			]
		},
		outputs: {
			fluid: [
				{ content: { fluid: 'kubejs:hydrolox', amount: 1000 } }
			]
		}
	}).id('kubejs:rocket_fuel_synthesis/hydrolox_from_lh2_lox')

	// ② 空加注器（手持储罐 30 B）：船体板×4 + 强化合金×4 + 高级流体储罐×1
	//    2026-12-25 用户改定：中心燃料箱 unbound:fuel_tank → MEK 高级流体储罐；四角空位填 MEK 强化合金。
	event.remove({ id: 'new_horizoncore:rocket_fuel_canister' })
	event.shaped('new_horizoncore:rocket_fuel_canister', [
		'APA',
		'PTP',
		'APA'
	], {
		A: 'mekanism:alloy_reinforced',        // 强化合金 ×4（四角）
		P: 'unbound:hull_plate',               // 船体板 ×4（上下左右）
		T: 'mekanism:advanced_fluid_tank'      // 高级流体储罐 ×1（中心）
	})

	console.info('[氢氧燃料] 已移植到初代火箭燃料合成机（电路#2）：液氢750 + 液氧250 → 氢氧燃料1000；加注器配方已注册')
})
