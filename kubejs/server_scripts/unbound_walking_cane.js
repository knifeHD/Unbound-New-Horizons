// ============================================================
// 铁质步行手杖（walking_cane:iron_cane）配方调整
//   原配方   " II" / "  I" / "  I"     I = minecraft:iron_ingot（4 个）
//     ├ 第 0 行第 1 列 = 手柄弯钩（保留铁锭）
//     └ 第 2 列 纵三格  = 杖身（3 个）→ 改为 c:rods/steel（IE 钢棒）
//   新配方   " IS" / "  S" / "  S"     S = c:rods/steel，I = minecraft:iron_ingot
//   骨架、产出（1 个）、group 全部不变
//
// 钻石步行手杖（walking_cane:diamond_cane）—— 2026-12-05 用户定稿
//   原工作台配方   " DD" / "  D" / "  D"   D = minecraft:diamond（4 个）→ 整条删除
//   改由基础激光雕刻机（MMCR 多方块 unboundmm:basic_laser_engraver）加工：
//     4 钻石 → 1 钻石步行手杖，30 秒（600t），64 FE/t
//     与半导体链的蚀刻/切割同池；4 个钻石塞同一个输入槽位
// ============================================================
ServerEvents.recipes(event => {

	event.remove({ id: 'walking_cane:iron_cane' })

	global.poolApi.regPoolRecipe(event, {
		type: 'minecraft:crafting_shaped',
		category: 'equipment',
		group: 'walking_cane:walking_canes',
		key: {
			I: { item: 'minecraft:iron_ingot' },
			S: { tag: 'c:rods/steel' }
		},
		pattern: [' IS', '  S', '  S'],
		result: { count: 1, id: 'walking_cane:iron_cane' }
	})

	console.info('[Unbound/步行手杖] 铁质步行手杖：杖身纵三格 铁锭 → 钢棒（手柄弯钩仍为铁锭）')

	// ------------------------------------------------------------
	// 钻石步行手杖：工作台配方退役 → 基础激光雕刻机 30 秒
	//    4 个钻石（同一槽位 count 4）→ 1 个钻石步行手杖
	// ------------------------------------------------------------
	event.remove({ id: 'walking_cane:diamond_cane' })

	global.poolApi.regPoolRecipe(event, {
		type: 'mmcr:machine_recipe',
		recipe_pool: 'unboundmm:basic_laser_engraver',
		tick_time: 600,
		parallelized: true,
		requirements: [
			{ type: 'minecraft:item', io: 'input', item: { item: 'minecraft:diamond' }, count: 4 },
			{ type: 'minecraft:item', io: 'output', stack: { id: 'walking_cane:diamond_cane', count: 1 } },
			{ type: 'neoforge:energy', io: 'input', fe_per_tick: 180 }
		]
	})

	console.info('[Unbound/步行手杖] 钻石步行手杖：工作台配方删除，改为激光雕刻机 4 钻石 / 30 秒')

	// ------------------------------------------------------------
	// 末影步行手杖（walking_cane:ender_cane）—— 2026-12-14 用户定稿
	//   原工作台无序：钻石手杖 + 末影之眼 + 黑曜石 → 整条删除
	//   改高级装配机 unbound:advanced_assembling：
	//     钻石手杖 + 末影之眼 + 黑曜石 + 强化合金×1 → ×1
	//   工时/功率用户未指定：按惯例 200t / 320 FE/t；无流体输入
	// ------------------------------------------------------------
	event.remove({ id: 'walking_cane:ender_cane' })

	event.custom({
		type: 'unbound:advanced_assembling',
		priority: 0,
		duration: 200,
		inputs: {
			item: [
				{ content: { item: 'walking_cane:diamond_cane', count: 1 } },   // 钻石步行手杖 ×1
				{ content: { item: 'minecraft:ender_eye', count: 1 } },          // 末影之眼 ×1
				{ content: { item: 'minecraft:obsidian', count: 1 } },           // 黑曜石 ×1
				{ content: { item: 'mekanism:alloy_reinforced', count: 1 } }     // 强化合金 ×1（本次新增）
			],
			forge_energy: [{ content: 320, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: 'walking_cane:ender_cane', count: 1 } }]
		}
	}).id('unbound:advanced_assembling/ender_cane')

	console.info('[Unbound/步行手杖] 末影步行手杖：工作台配方删除，改高级装配机 钻石手杖+末影之眼+黑曜石+强化合金×1（200t/320FE/t）')

	// ------------------------------------------------------------
	// 下界合金步行手杖（walking_cane:netherite_cane）—— 2026-12-27 用户定稿
	//   原锻造台配方（下界合金升级模板 + 钻石手杖 + 下界合金锭）→ 整条删除
	//   改精英高端装配机 unbound:elite_assembling：
	//     末影步行手杖 ×1 + 下界合金升级模板 ×1 + 下界合金锭 ×1 → ×1
	//   工时/功率按精英高端标准（高级款 ×0.6 时长 / ×4 功率）：120t / 1280 FE/t
	// ------------------------------------------------------------
	event.remove({ id: 'walking_cane:netherite_cane_smithing' })
	event.remove({ type: 'minecraft:smithing_transform', output: 'walking_cane:netherite_cane' })

	event.custom({
		type: 'unbound:elite_assembling',
		priority: 0,
		duration: 120,
		inputs: {
			item: [
				{ content: { item: 'walking_cane:ender_cane', count: 1 } },                       // 末影步行手杖 ×1
				{ content: { item: 'minecraft:netherite_upgrade_smithing_template', count: 1 } }, // 下界合金升级模板 ×1
				{ content: { item: 'minecraft:netherite_ingot', count: 1 } }                      // 下界合金锭 ×1
			],
			forge_energy: [{ content: 1280, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: 'walking_cane:netherite_cane', count: 1 } }]
		}
	}).id('unbound:elite_assembling/netherite_cane')

	console.info('[Unbound/步行手杖] 下界合金手杖：锻造台配方删除，改精英高端装配机 末影手杖+下界合金模板+下界合金锭（120t/1280FE/t）')
})
