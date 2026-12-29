// ============================================================
// 高强纤维 · 生物培养罐直接培养额外配方（2026-12-29）
//
//   机器：new_horizoncore:bio_reactor（生物培养罐，HV 1024 FE/t）
//   时间：500T（25 秒）
//   输入：种子液 400mB + 淀粉×2 + 工业冷却液 40mB + 再生培养液 20mB
//   输出：new_horizoncore:high_strength_fiber ×3
//   电路：#5（bio_reactor 现有 49 条配方占用 #1–#4、#7–#34，#5/#6 空闲，
//         且 MachineCircuit.MAX = 34；同号下无其它配方，绝无抢料冲突）
//
//   注：这是「额外配方」，不移除原有冰丝菌产线中的 10%/12% 概率副产物高强纤维。
//   /reload 生效，无需重启。
// ============================================================

ServerEvents.recipes(event => {
	const ENERGY = n => ({ content: n, perTick: true })
	const I = (id, count) => ({ content: { item: id, count: count || 1 } })
	const F = (fluid, amount) => ({ content: { fluid: fluid, amount: amount } })
	const N = 'new_horizoncore:'
	const K = 'kubejs:'

	event.custom({
		type: N + 'bio_reactor',
		priority: 0,
		duration: 500,
		data: { nh_circuit: 5 },
		inputs: {
			forge_energy: [ENERGY(1024)],
			item: [I(N + 'starch', 2)],
			fluid: [
				F(K + 'seed_liquid', 400),
				F(K + 'industrial_coolant', 40),
				F(K + 'regen_medium', 20)
			]
		},
		outputs: {
			item: [I(N + 'high_strength_fiber', 3)]
		}
	}).id('new_horizoncore:lines/high_strength_fiber_direct')

	console.info('[高强纤维] 生物培养罐额外配方已注册：#5 / 500T / 1024 FE/t / 高强纤维×3')
})
