// ============================================================
// 电动扳手系列（HV） + 能量球（超大型电池）· 精英高端装配机配方（2026-12-27 用户定稿）
//
//   用户口径：
//     · 只用精英高端装配机 unbound:elite_assembling（不走高级/基础装配机、不走工作台）；
//     · 材料用精英高端部件（elite_motor / elite_piston / elite_sensor / elite_robot_arm /
//       elite_field_generator 等）+ 镍铌基塔合金板（原 718 合金板）+ 极高压线圈 + 液态焊锡；
//     · 编程电路固定 #20（data.nh_circuit = 20）；
//     · 精英标准功率 1408 FE/t（352 × 4）。
//
//   物品：
//     电动扳手单元头  new_horizoncore:electric_wrench_head
//     电动扳手单元    new_horizoncore:electric_wrench_unit   （HV：电量 29400 / 扳手头耐久 6087）
//     电动扳手        new_horizoncore:electric_wrench        （HV 等级 5）
//     能量球          new_horizoncore:energy_orb             （超大型电池 300000 FE = 大型 ×3）
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var MACHINE = 'unbound:elite_assembling'
	var FE = 1408
	var S = 'kubejs:liquid_solder'
	var PLATE718 = 'kubejs:alloy_718_plate'          // 镍铌基塔合金板（原 718 合金板）
	var COIL = 'new_horizoncore:extreme_hv_coil'    // 极高压线圈
	var MOTOR = 'new_horizoncore:elite_motor'
	var PISTON = 'new_horizoncore:elite_piston'
	var SENSOR = 'new_horizoncore:elite_sensor'
	var ARM = 'new_horizoncore:elite_robot_arm'
	var FIELD = 'new_horizoncore:elite_field_generator'
	var LARGE_BATT = 'new_horizoncore:large_mobile_battery'

	// [id 后缀, 产物, 数量, 时长t, 焊锡mB, [[物品,数量]...]]
	var TABLE = [
		// 电动扳手单元头：718 板承力 + 精英马达/活塞/传感器 + 极高压线圈
		['electric_wrench_head', 'new_horizoncore:electric_wrench_head', 1, 140, 20,
			[[PLATE718, 2], [MOTOR, 1], [PISTON, 1], [SENSOR, 1], [COIL, 2]]],

		// 电动扳手单元（HV）：大型移动电池作能量载体 + 双精英马达 + 精英机械臂 + 718 板 + 极高压线圈
		['electric_wrench_unit', 'new_horizoncore:electric_wrench_unit', 1, 200, 20,
			[[LARGE_BATT, 1], [MOTOR, 2], [ARM, 1], [SENSOR, 1], [PLATE718, 3], [COIL, 6]]],

		// 完整电动扳手：单元头 + 单元 + 精英力场发生器/机械臂/传感器总装
		['electric_wrench', 'new_horizoncore:electric_wrench', 1, 160, 20,
			[['new_horizoncore:electric_wrench_head', 1], ['new_horizoncore:electric_wrench_unit', 1],
				[FIELD, 1], [ARM, 1], [SENSOR, 1]]],

		// 能量球（超大型电池 300000 FE = 大型 ×3）：大型移动电池核心 + 双精英力场发生器约束能量场
		//   + 双精英传感器 + 718 板 + 极高压线圈 ×8
		['energy_orb', 'new_horizoncore:energy_orb', 1, 300, 40,
			[[LARGE_BATT, 1], [FIELD, 2], [SENSOR, 2], [PLATE718, 4], [COIL, 8]]]
	]

	var done = 0
	var failed = []
	TABLE.forEach(function (row) {
		var rid = row[0], out = row[1], n = row[2], time = row[3], solder = row[4], items = row[5]
		try {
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
				},
				data: { nh_circuit: 20 }
			}).id('unbound:elite_assembling/' + rid)
			done++
		} catch (e) {
			failed.push(rid + ' :: ' + e)
		}
	})

	console.info('[电动扳手] 精英高端装配机配方 ' + done + '/' + TABLE.length +
		'（编程电路 #20；1408 FE/t）：单元头 / HV 单元 / 完整电动扳手 / 能量球（超大型电池 300000 FE）')
	if (failed.length) console.error('[电动扳手] 配方失败：' + failed.join(' | '))
})
