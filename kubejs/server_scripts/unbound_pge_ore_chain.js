// ============================================================
// unbound_pge_ore_chain.js —— 铂族矿链两条（2026-12-27 用户定稿）
//
//   粗砷铂矿(new_horizoncore:raw_sperrylite)
//     → 砷铂矿碎块(clump_sperrylite) → 污浊砷铂矿粉(dirty_dust_sperrylite)
//     → 砷铂矿粉(dust_sperrylite)
//   粗锇铱矿(new_horizoncore:raw_osmiridium)
//     → 锇铱矿碎块(clump_osmiridium) → 污浊锇铱矿粉(dirty_dust_osmiridium)
//     → 锇铱矿粉(dust_osmiridium)
//
// 物品全部在 COREMOD（new_horizoncore 命名空间，NHItems.CORE_ITEMS），
// 挂 UNBOUND-新视野「材料」页；本脚本只管标签 + 加工配方（可 /reload）。
// 配方口径与 unbound_ore_chain.js 统一矿链完全一致：
//   粗矿 → 碎块：SAG 2(+25%) / IE 碎石机 2(+25%) / 锤子 2 / MEK 粉碎机 3
//   碎块 → 污浊粉：SAG 3(+25%) / IE 碎石机 3(+25%) / 锤子 3 / MEK 粉碎机 4
//   污浊粉 → 干净粉：IE 灌装机 + 水 250mB / MEK 富集室
//   矿石 → 粗矿：SAG 1 / IE 碎石机 1（矿石默认掉落已由战利品表给出粗矿）
// 锭/下游产物暂未定义（用户本轮只要求到「粉」为止）。
// ============================================================
ServerEvents.tags('item', event => {
	const CHAINS = [
		{ k: 'sperrylite', ore: 'kubejs:sperrylite_ore' },
		{ k: 'osmiridium', ore: 'unbound:osmiridium_ore' }
	]
	CHAINS.forEach(c => {
		event.add(`c:raw_materials/${c.k}`, `new_horizoncore:raw_${c.k}`)
		event.add(`c:clumps/${c.k}`, `new_horizoncore:clump_${c.k}`)
		event.add(`c:dirty_dusts/${c.k}`, `new_horizoncore:dirty_dust_${c.k}`)
		event.add(`c:dusts/${c.k}`, `new_horizoncore:dust_${c.k}`)
		event.add(`c:ores/${c.k}`, c.ore)
	})
})

ServerEvents.recipes(event => {
	const CHAINS = [
		{ k: 'sperrylite', raw: 'new_horizoncore:raw_sperrylite', clump: 'new_horizoncore:clump_sperrylite',
		  dirty: 'new_horizoncore:dirty_dust_sperrylite', dust: 'new_horizoncore:dust_sperrylite' },
		{ k: 'osmiridium', raw: 'new_horizoncore:raw_osmiridium', clump: 'new_horizoncore:clump_osmiridium',
		  dirty: 'new_horizoncore:dirty_dust_osmiridium', dust: 'new_horizoncore:dust_osmiridium' }
	]

	CHAINS.forEach(m => {
		// ── 1) 粗矿 → 碎块 ──
		event.custom({
			type: 'enderio:sag_milling', energy: 1200,
			input: { tag: `c:raw_materials/${m.k}` },
			outputs: [
				{ item: { count: 2, id: m.clump } },
				{ item: { count: 1, id: m.clump }, chance: 0.25 }
			]
		})
		event.custom({
			type: 'immersiveengineering:crusher', energy: 3000,
			input: { tag: `c:raw_materials/${m.k}` },
			result: { basePredicate: { item: m.clump }, count: 2 },
			secondaries: [{ output: { item: m.clump, count: 1 }, chance: 0.25 }]
		})
		event.custom({
			type: 'immersiveengineering:hammer_crushing',
			input: { tag: `c:raw_materials/${m.k}` },
			result: { id: m.clump, count: 2 }
		})
		event.custom({
			type: 'mekanism:crushing',
			input: { count: 1, tag: `c:raw_materials/${m.k}` },
			output: { count: 3, id: m.clump }
		})

		// ── 矿石 → 粗矿（兜底：方块直接掉落已给粗矿，这里补机器通道）──
		event.custom({
			type: 'enderio:sag_milling', energy: 1200,
			input: { tag: `c:ores/${m.k}` },
			outputs: [{ item: { count: 1, tag: `c:raw_materials/${m.k}` } }]
		})
		event.custom({
			type: 'immersiveengineering:crusher', energy: 3000,
			input: { tag: `c:ores/${m.k}` },
			result: { basePredicate: { tag: `c:raw_materials/${m.k}` }, count: 1 }
		})

		// ── 2) 碎块 → 污浊粉 ──
		event.custom({
			type: 'enderio:sag_milling', energy: 1600,
			input: { item: m.clump },
			outputs: [
				{ item: { count: 3, id: m.dirty } },
				{ item: { count: 1, id: m.dirty }, chance: 0.25 }
			]
		})
		event.custom({
			type: 'immersiveengineering:crusher', energy: 3200,
			input: { item: m.clump },
			result: { basePredicate: { item: m.dirty }, count: 3 },
			secondaries: [{ output: { item: m.dirty, count: 1 }, chance: 0.25 }]
		})
		event.custom({
			type: 'immersiveengineering:hammer_crushing',
			input: { item: m.clump },
			result: { id: m.dirty, count: 3 }
		})
		event.custom({
			type: 'mekanism:crushing',
			input: { count: 1, item: m.clump },
			output: { count: 4, id: m.dirty }
		})

		// ── 3) 污浊粉 → 干净粉（洗净口：IE 灌装机 / MEK 富集室）──
		event.custom({
			type: 'immersiveengineering:bottling_machine',
			input: { basePredicate: { item: m.dirty }, count: 1 },
			fluid: { tag: 'minecraft:water', amount: 250 },
			results: [{ basePredicate: { item: m.dust }, count: 1 }]
		})
		event.custom({
			type: 'mekanism:enriching',
			input: { count: 1, tag: `c:dirty_dusts/${m.k}` },
			output: { count: 1, id: m.dust }
		})
	})
	console.info('[铂族矿链] 砷铂矿 / 锇铱矿：粗矿→碎块→污浊粉→干净粉 配方与标签已注册')
})
