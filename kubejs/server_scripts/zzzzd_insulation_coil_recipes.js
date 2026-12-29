// ============================================================
// 隔热夹层 / 5N 超强集热线圈 · 精英装配机配方（2026-12-29）
//
//   统一走精英高端装配机 unbound:elite_assembling，1408 FE/t（352×4 精英高端标准），
//   单流体槽吃液态焊锡 kubejs:liquid_solder（槽容量 32000mB，3B 焊锡可容纳）。
//   电路编号显式固定为 #23 / #24，与 zzzzc 的 #18/#19/#21/#22 及现有固定号
//   #7–#17 / #20 / #25–#33 全部互异，绝不撞号；纯 server 脚本，/reload 生效。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var MACHINE = 'unbound:elite_assembling'
	var FE = 1408                                   // 352 × 4（精英高端标准）
	var SOLDER = 'kubejs:liquid_solder'

	var INSULATION = 'new_horizoncore:thermal_insulation'  // 隔热夹层
	var FRAME718 = 'new_horizoncore:alloy718_casing_frame' // 718 合金框架
	var PLATE718 = 'kubejs:alloy_718_plate'                // 718 合金板
	var INGOT718 = 'kubejs:alloy_718'                      // 718 合金锭
	var COTTON = 'kubejs:insulation_cotton'                // 隔热棉
	var PTFE = 'kubejs:tetrafluoroethylene_sheet'          // 聚四氟乙烯片
	var COIL5N = 'new_horizoncore:htr_coil_mk6'            // 5N 超强集热线圈
	var ALLOY5N = 'new_horizoncore:5n_composite_alloy'     // 5N 复合合金锭
	var HOPG = 'kubejs:hop_graphite_ingot'                 // 高定向热解石墨锭
	var ALUMINA = 'kubejs:alumina_brick'                   // 氧化铝陶瓷砖

	// [id 后缀, 产物, 数量, 时长t, 焊锡mB, [[物品, 数量]...], 电路号]
	var TABLE = [
		// 隔热夹层 ×3：1×718合金框架 + 6×718合金板 + 8×隔热棉 + 8×聚四氟乙烯片 + 30mB焊锡
		['thermal_insulation', INSULATION, 3, 180, 30,
			[[FRAME718, 1], [PLATE718, 6], [COTTON, 8], [PTFE, 8]], 23],

		// 5N 超强集热线圈 ×4：8×5N合金锭 + 8×HOPG锭 + 4×氧化铝陶瓷砖 + 2×718合金锭 + 3B焊锡
		['htr_coil_mk6', COIL5N, 4, 240, 3000,
			[[ALLOY5N, 8], [HOPG, 8], [ALUMINA, 4], [INGOT718, 2]], 24]
	]

	var done = 0
	var failed = []
	TABLE.forEach(function (row) {
		var rid = row[0], out = row[1], count = row[2], time = row[3], solder = row[4], items = row[5], circuit = row[6]
		try {
			event.remove({ type: MACHINE, output: out })
			event.remove({ type: 'unbound:advanced_assembling', output: out })
			event.remove({ type: 'unbound:assembling', output: out })
			event.remove({ type: 'minecraft:crafting_shaped', output: out })
			event.remove({ type: 'minecraft:crafting_shapeless', output: out })

			event.custom({
				type: MACHINE,
				duration: time,
				priority: 0,
				data: { nh_circuit: circuit },
				inputs: {
					item: items.map(function (it) {
						return { content: { item: it[0], count: it[1] } }
					}),
					fluid: [{ content: { fluid: SOLDER, amount: solder } }],
					forge_energy: [{ content: FE, perTick: true }]
				},
				outputs: {
					item: [{ content: { item: out, count: count } }]
				}
			}).id(MACHINE + '/' + rid)
			done++
		} catch (e) {
			failed.push(rid + ' :: ' + e)
		}
	})

	console.info('[隔热夹层/5N线圈] 精英高端装配机 ' + done + '/' + TABLE.length +
		' 条（隔热夹层×3 / 5N超强集热线圈×4；' + FE + ' FE/t）')
	if (failed.length) console.error('[隔热夹层/5N线圈] 失败：' + failed.join(' | '))
})
