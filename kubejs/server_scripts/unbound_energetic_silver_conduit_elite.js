// ============================================================
// 充能银能量导管（enderio_evolution:energetic_silver_energy_conduit）—— 2026-12-27 用户定稿
//   原工作台配方（EIO 原版 2 条）：
//     enderio_evolution:conduit/energetic_silver_energy_conduit
//     enderio_evolution:conduit/energetic_silver_energy_conduit_from_diamond
//   + KJS 涂胶树脂替代 2 条（已从 unbound_conduit_binder_sub.js 源码删除）
//     kubejs:conduit_alt/conduit_energetic_silver_energy_conduit
//     kubejs:conduit_alt/conduit_energetic_silver_energy_conduit_from_diamond
//   → 全部退役，改走精英高端装配机 unbound:elite_assembling，25 号电路：
//       4 充能银锭 + 40mB 四氟乙烯 + 2 极高压线圈 + 1 原子合金 → 8 个充能银能量导管
//   注：EIO 导管物品本体是 enderio:conduit，种类写在组件 enderio:conduit 上；
//       MBD 配方输入/输出带组件物品必须用 neoforge:components 原料写法。
// ============================================================
ServerEvents.recipes(event => {
	// 删原版 EIO 两个工作台配方 + KJS 两个替代配方（按 id）
	event.remove({ id: 'enderio_evolution:conduit/energetic_silver_energy_conduit' })
	event.remove({ id: 'enderio_evolution:conduit/energetic_silver_energy_conduit_from_diamond' })
	event.remove({ id: 'kubejs:conduit_alt/conduit_energetic_silver_energy_conduit' })
	event.remove({ id: 'kubejs:conduit_alt/conduit_energetic_silver_energy_conduit_from_diamond' })

	try {
		event.custom({
			type: 'unbound:elite_assembling',
			priority: 0,
			duration: 200,
			inputs: {
				item: [
					{ content: { item: 'enderio_evolution:energetic_silver_ingot', count: 4 } },        // 充能银锭 ×4
					{ content: { item: 'new_horizoncore:extreme_hv_coil', count: 2 } },                 // 极高压线圈 ×2
					{ content: { item: 'mekanism:alloy_atomic', count: 1 } }                            // 原子合金 ×1
				],
				fluid: [
					{ content: { fluid: 'kubejs:tetrafluoroethylene', amount: 40 } }                    // 四氟乙烯 40mB
				],
				forge_energy: [{ content: 1280, perTick: true }]                                       // 精英高端标准 1280 FE/t
			},
			outputs: {
				item: [{
					content: {
						type: 'neoforge:components',
						items: 'enderio:conduit',
						components: { 'enderio:conduit': 'enderio_evolution:energetic_silver_energy_conduit' },
						strict: true,
						count: 8
					}
				}]
			},
			data: { nh_circuit: 25 }
		}).id('unbound:elite_assembling/energetic_silver_energy_conduit')
		console.info('[充能银线缆] 工作台配方全部删除；精英高端装配机 4充能银锭+40mB四氟乙烯+2极高压线圈+1原子合金 → 充能银能量导管×8（电路 25，200t/1280FE/t）')
	} catch (e) {
		console.error('[充能银线缆] 配方注册失败：' + e)
	}
})
