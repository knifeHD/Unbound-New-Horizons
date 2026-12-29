// ============================================================
// 镍铌基塔合金转子 · 精英装配机配方（2026-12-29）
//
//   走精英高端装配机 unbound:elite_assembling，1408 FE/t（352×4 精英高端标准），
//   单流体槽吃液态焊锡 kubejs:liquid_solder 20mB。
//   电路编号显式固定 #3：与 zzzzc（#18/#19/#21/#22/#34）、zzzzd（#23/#24）
//   及现有固定号 #7–#17 / #20 / #25–#33 全部互异，绝不撞号。
//   纯 server 脚本，/reload 生效。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var MACHINE = 'unbound:elite_assembling'
	var OUT = 'new_horizoncore:alloy718_rotor'             // 镍铌基塔合金转子
	var PLATE718 = 'kubejs:alloy_718_plate'                // 718 合金板
	var ROD718 = 'kubejs:alloy_718_rod'                    // 718 合金杆
	var FRAME718 = 'new_horizoncore:alloy718_casing_frame' // 718 合金框架
	var SOLDER = 'kubejs:liquid_solder'
	var FE = 1408
	var CIRCUIT = 3
	var DURATION = 200

	event.remove({ type: MACHINE, output: OUT })
	event.remove({ type: 'unbound:advanced_assembling', output: OUT })
	event.remove({ type: 'unbound:assembling', output: OUT })
	event.remove({ type: 'minecraft:crafting_shaped', output: OUT })
	event.remove({ type: 'minecraft:crafting_shapeless', output: OUT })

	event.custom({
		type: MACHINE,
		duration: DURATION,
		priority: 0,
		data: { nh_circuit: CIRCUIT },
		inputs: {
			item: [
				{ content: { item: PLATE718, count: 16 } },
				{ content: { item: ROD718, count: 2 } },
				{ content: { item: FRAME718, count: 1 } }
			],
			fluid: [{ content: { fluid: SOLDER, amount: 20 } }],
			forge_energy: [{ content: FE, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: OUT, count: 1 } }]
		}
	}).id(MACHINE + '/alloy718_rotor')

	console.info('[718转子] 精英高端装配机 1 条（16×718板 + 2×718杆 + 1×718框架 + 20mB焊锡；' +
		FE + ' FE/t，' + DURATION + 't，电路 #' + CIRCUIT + '）')
})
