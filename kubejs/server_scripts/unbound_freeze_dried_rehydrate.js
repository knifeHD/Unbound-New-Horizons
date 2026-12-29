// ============================================================
// 冻干菌群复水还原（2026-12-28 用户定稿：严格对应冻干上游原料）
//   上游（unbound_line_recipes.js 工业真空冷冻机）：
//     fz_dry_culture #12：seed_liquid 500 + cryoprotectant×1 + industrial_coolant 50
//                         → freeze_dried_culture×1
//     fz_dry_enzyme  #11：cryo_enzyme×2 + industrial_coolant 50
//                         → freeze_dried_enzyme×2
//   本脚本按「原来是什么冻干成的，还原后就是那个原材料」一一反推：
//     freeze_dried_culture×1 + 融水 500 → seed_liquid 500 + cryoprotectant×1
//     freeze_dried_enzyme×2  + 融水 50  → cryo_enzyme×2
//   复用现有 F 线生物培养罐 unbound:bio_reactor，电路 #33 / #34（不与既有 1~4 / 20~32 冲突）。
//   还原出的 seed_liquid 可直接进入 f5_* 常规菌群培养链，cryo_enzyme 即常规低温酶。
// ============================================================
ServerEvents.recipes(event => {
	const ENERGY = n => ({ content: n, perTick: true })
	const I = (id, count) => ({ content: { item: id, count: count || 1 } })
	const F = (fluid, amount) => ({ content: { fluid: fluid, amount: amount } })
	const N = 'new_horizoncore:'
	const K = 'kubejs:'

	const reg = (id, circuit, dur, fe, inputs, outputs) => {
		event.custom({
			type: N + 'bio_reactor',
			priority: 0,
			duration: dur,
			data: { nh_circuit: circuit },
			inputs: inputs,
			outputs: outputs
		}).id('new_horizoncore:lines/' + id)
	}

	// 冻干菌粉 → 种子液 500 + 低温保护蛋白×1（严格对应 fz_dry_culture #12 的原料）
	reg('rehydrate_dried_culture', 33, 160, 1024,
		{ forge_energy: [ENERGY(1024)], item: [I(N + 'freeze_dried_culture', 1)],
		  fluid: [F(K + 'meltwater', 500)] },
		{ item: [I(N + 'cryoprotectant', 1)], fluid: [F(K + 'seed_liquid', 500)] })

	// 冻干低温酶×2 → 低温酶×2（严格对应 fz_dry_enzyme #11 的原料）
	reg('rehydrate_dried_enzyme', 34, 160, 1024,
		{ forge_energy: [ENERGY(1024)], item: [I(N + 'freeze_dried_enzyme', 2)],
		  fluid: [F(K + 'meltwater', 50)] },
		{ item: [I(N + 'cryo_enzyme', 2)] })

	console.info('[冻干复水] 2 条严格反推：冻干菌粉→种子液500+保护蛋白1（#33）、冻干低温酶×2→低温酶×2（#34）')
})
