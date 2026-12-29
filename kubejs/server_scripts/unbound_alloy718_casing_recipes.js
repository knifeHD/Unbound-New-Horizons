// ============================================================
// 通用 718 合金机壳 + 718 合金机壳框架 · 本体配方（2026-12-26 用户定稿）
//
//   用户口径：
//     · 配方结构与【通用钛机壳 / 钛机壳框架】（unbound_machine_recipes.js）一样：
//         钛机壳框架 = 8 钛棒 → 2 个（120t / 焊锡 20mB / 352 FE·t）
//         通用钛机壳 = 4 钛板 + 1 钛机壳框架 → 1 个（140t / 焊锡 20mB / 352 FE·t）
//       718 版把钛板/钛棒换成精英高端同系的 718 合金板 / 718 合金棒；
//     · 只能走【精英高端装配机】unbound:elite_assembling（不走高级装配机、不走工作台）；
//     · 数值按精英高端标准（相对高级款：时长 ×0.6、功耗 ×4）：
//         718 合金框架  = 8 718 棒 → 2 个，72t  / 1408 FE·t / 焊锡 20mB
//         通用 718 机壳 = 4 718 板 + 1 718 合金框架 → 1 个，84t / 1408 FE·t / 焊锡 20mB
//       （与 zzzz_elite_high_bridge.js 对精英配方的换算口径一致）
//   ⚠ 两条都是直接 event.custom 写 elite_assembling，不经 advanced_assembling，
//     所以不会被桥接脚本再复制一份；同时清掉其它装配机/工作台的残留配方。
//   ⚠ Rhino：forEach 回调里不用 const，统一 var。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var MACHINE = 'unbound:elite_assembling'
	var FE = 1408              // 352 × 4（精英高端标准）
	var S = 'kubejs:liquid_solder'

	var PLATE718 = 'kubejs:alloy_718_plate'      // 718 合金板
	var ROD718 = 'kubejs:alloy_718_rod'          // 718 合金棒
	var FRAME718 = 'new_horizoncore:alloy718_casing_frame'
	var CASING718 = 'new_horizoncore:common_alloy718_casing'

	// [id 后缀, 产物, 数量, 时长t, 焊锡mB, [[物品,数量]...]]
	var TABLE = [
		// 718 合金机壳框架：8 根 718 棒焊成 2 个方框（对齐钛机壳框架）
		['alloy718_casing_frame', FRAME718, 2, 72, 20,
			[[ROD718, 8]]],

		// 通用 718 合金机壳：4 块 718 板包 1 个 718 框架（对齐通用钛机壳）
		['common_alloy718_casing', CASING718, 1, 84, 20,
			[[PLATE718, 4], [FRAME718, 1]]]
	]

	var done = 0
	var failed = []
	TABLE.forEach(function (row) {
		var rid = row[0], out = row[1], n = row[2], time = row[3], solder = row[4], items = row[5]
		try {
			// 只保留精英高端装配机版本：其余装配线 / 工作台残留全部清掉
			event.remove({ type: 'unbound:elite_assembling', output: out })
			event.remove({ type: 'unbound:advanced_assembling', output: out })
			event.remove({ type: 'unbound:assembling', output: out })
			event.remove({ type: 'minecraft:crafting_shaped', output: out })
			event.remove({ type: 'minecraft:crafting_shapeless', output: out })

			event.custom({
				type: MACHINE,
				duration: time,
				priority: 0,
				inputs: {
					item: items.map(function (it) {
						return { content: { item: it[0], count: it[1] } }
					}),
					fluid: [{ content: { fluid: S, amount: solder } }],
					forge_energy: [{ content: FE, perTick: true }]
				},
				outputs: {
					item: [{ content: { item: out, count: n } }]
				}
			}).id('unbound:elite_assembling/' + rid)

			done++
		} catch (e) {
			failed.push(rid + ' :: ' + e)
		}
	})

	console.info('[718机壳] 精英高端装配机 ' + done + '/' + TABLE.length +
		' 条（718棒×8→2框架；718板×4+框架×1→1机壳；' + FE + ' FE/t；焊锡 20mB）')
	if (failed.length) console.error('[718机壳] 失败：' + failed.join(' | '))
})
