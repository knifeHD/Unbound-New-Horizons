// ============================================================
// 火箭燃料 → 煤油 (RP-1) 产线重构
// 考据：人类第一种载人火箭 = 苏联东方一号 Vostok 1（1961-04-12，加加林），
//       由 Vostok-K 8K72K 发射，三级均用液氧/煤油（LOX / RP-1，苏牌 T-1）。
//       故"对应的燃料名字"= 煤油 / RP-1。
// 产物流体真实 ID = unbound:rocket_fuel（包内燃气轮机配方已在用）；
//       unbound:chemical 只是 lang 内部别名，不能当流体 ID。
// 删除：燃料厂配方 + 火箭燃料罐两条工作台配方；方块/物品/硬编码逻辑均保留。
// 2026-12-25 用户定稿：煤油配方从 MMCR 化学反应釜移植到
//   COREMOD 新机器「初代火箭燃料合成机」(new_horizoncore:early_rocket_fuel_synthesizer)，
//   配方类型 new_horizoncore:rocket_fuel_synthesis（编程电路固定 #1）。
//   输入：煤焦油 600 mB(流体) + 氢 1500 mB(MEK 化学品) → 输出：火箭燃料 600 mB(流体)。
// ============================================================

ServerEvents.recipes(event => {
	// ---------- ① 删除旧配方（只删配方，不动方块/物品/机器逻辑）----------
	event.remove({ id: 'unbound:refinery' })                       // 燃料厂合成配方
	event.remove({ id: 'unbound:fuel_canister_from_hydrogen' })     // 燃料罐（氢电池路线）
	event.remove({ id: 'unbound:fuel_canister_from_methane' })      // 燃料罐（甲烷晶体路线）

	// ---------- ② 煤油产线：初代火箭燃料合成机（2026-12-25 移植，不再走化学反应釜） ----------
	// 煤焦油 600mB(流体) + 氢 1500mB(MEK 化学品) → 火箭燃料 600mB(流体)；400t / 210 FE/t
	// 固定编程电路 #1（见 CircuitAssignments.pinnedOf）。
	// 旧化学反应釜配方显式删除兜底（/reload 时旧动态数据包若有残留一并清掉）。
	event.remove({ id: 'unboundmm:chem_reactor/kerosene_from_coal_tar' })
	event.custom({
		type: 'new_horizoncore:rocket_fuel_synthesis',
		priority: 0,
		duration: 400,
		inputs: {
			fluid: [
				{ content: { fluid: 'kubejs:coal_tar', amount: 600 } }
			],
			mek_chemical: [
				{ content: { chemical: 'mekanism:hydrogen', amount: 1500 } }
			],
			forge_energy: [
				{ content: 210, perTick: true }
			]
		},
		outputs: {
			fluid: [
				{ content: { fluid: 'unbound:rocket_fuel', amount: 600 } }
			]
		}
	}).id('kubejs:rocket_fuel_synthesis/kerosene_from_coal_tar')

	console.info('[煤油产线] 已删燃料厂/燃料罐3条旧配方；煤油配方移植到初代火箭燃料合成机（电路#1）：煤焦油600+氢1500 → 煤油600（400t / 210FE/t）')
})
