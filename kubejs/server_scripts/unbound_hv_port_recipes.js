// ============================================================
// HV 通用接口 ×12 —— 配方（2026-12-26 用户定稿）
//
//   12 个方块 = MV 通用接口同款结构（物品 / 流体 / 化学品 / 电源各进各出）
//              + HV 室内传输口 ×4（流体 / 化学品各进各出）
//   口径：和 MV 接口配方同构，只是全部升为精英高端档：
//     · 机器   = 精英高端装配机 unbound:elite_assembling（只走精英机）
//     · 机壳   = new_horizoncore:common_alloy718_casing ×1（通用 718 合金机壳）
//     · 基板   = kubejs:alloy_718_plate ×2（对应 MV 的钛板×2）
//     · 端子排 = kubejs:port_terminal_strip ×1（同 MV）
//     · 功能件 = 精英传送带 / 精英泵 / 高级化学品罐 / 极高压线圈×2（按接口类型，对齐 MV）
//     · 方向件 = 精英传感器(进) / 精英发射器(出)（同 MV 的传感器/发射器）
//     · 区分件 = HV 通用口 ltxi:t3_circuit（精英电路芯片）
//              = HV 室内口 kubejs:alloy_718_ring（718 合金环，对应 MV 室内口的钛环）
//     · 流体   = 液态焊锡 20mB（化学品 25mB，同 MV）+ 四氟乙烯 20~40mB（mek_chemical 通道，同精英机器）
//     · 工时 / 功耗 = 精英标准：MV 140t/160t ×0.6、352 FE/t ×4 → 84t/96t、1408 FE/t
//     · 产出   = 2 个（同 MV）
//
//   ⚠ Rhino：回调里只用 var；id 显式给方便 JEI 反查。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var CASING = 'new_horizoncore:common_alloy718_casing'   // 通用 718 合金机壳
	var PLATE = 'kubejs:alloy_718_plate'                     // 718 合金板
	var TERM = 'kubejs:port_terminal_strip'                  // 接口端子排
	var RING = 'kubejs:alloy_718_ring'                       // 718 合金环（室内口区分件）
	var BELT = 'new_horizoncore:elite_conveyor'              // 精英传送带
	var PUMP = 'new_horizoncore:elite_pump'                  // 精英泵
	var COIL = 'new_horizoncore:extreme_hv_coil'             // 极高压线圈
	var SENSOR = 'new_horizoncore:elite_sensor'              // 精英传感器（入口方向区分）
	var EMIT = 'new_horizoncore:elite_emitter'               // 精英发射器（出口方向区分）
	var CIRC = 'ltxi:t3_circuit'                             // 精英电路芯片
	var TANK = 'mekanism:advanced_chemical_tank'             // 高级化学品罐（同 MV 化学品口）
	var SOLDER = 'kubejs:liquid_solder'
	var TFE = 'unbound:tetrafluoroethylene'                  // 四氟乙烯（MEK 化学品）
	var FE = 1408                                            // 352 × 4（精英标准）

	// [id, 产品, 数量, 工时, 焊锡mB, 四氟乙烯mB, [[物品, 数量]...]]
	var TABLE = [
		// ── 物品接口（对应 MV：TERM1 + 板2 + 传送带1 + 传感器/发射器1 + 芯片） ──
		['hv_item_port_in', 'new_horizoncore:hv_item_port_in', 2, 84, 20, 30,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [BELT, 1], [SENSOR, 1], [CIRC, 1]]],
		['hv_item_port_out', 'new_horizoncore:hv_item_port_out', 2, 84, 20, 30,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [BELT, 1], [EMIT, 1], [CIRC, 1]]],
		// ── 流体接口（对应 MV：TERM1 + 板2 + 泵1 + 传感器/发射器1 + 芯片） ──
		['hv_fluid_port_in', 'new_horizoncore:hv_fluid_port_in', 2, 84, 20, 30,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [PUMP, 1], [SENSOR, 1], [CIRC, 1]]],
		['hv_fluid_port_out', 'new_horizoncore:hv_fluid_port_out', 2, 84, 20, 30,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [PUMP, 1], [EMIT, 1], [CIRC, 1]]],
		// ── 化学品接口（对应 MV：TERM1 + 板2 + 化学品罐1 + 传感器/发射器1 + 芯片） ──
		['hv_chemical_port_in', 'new_horizoncore:hv_chemical_port_in', 2, 96, 25, 40,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [TANK, 1], [SENSOR, 1], [CIRC, 1]]],
		['hv_chemical_port_out', 'new_horizoncore:hv_chemical_port_out', 2, 96, 25, 40,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [TANK, 1], [EMIT, 1], [CIRC, 1]]],
		// ── 电源接口（对应 MV：TERM1 + 板2 + 线圈2 + 传感器/发射器1 + 芯片） ──
		['hv_energy_port_in', 'new_horizoncore:hv_energy_port_in', 2, 84, 20, 30,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [COIL, 2], [SENSOR, 1], [CIRC, 1]]],
		['hv_energy_port_out', 'new_horizoncore:hv_energy_port_out', 2, 84, 20, 30,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [COIL, 2], [EMIT, 1], [CIRC, 1]]],
		// ── HV 室内传输口（对应 MV 室内：区分件改用 718 合金环） ──
		['hv_indoor_fluid_port_in', 'new_horizoncore:hv_indoor_fluid_port_in', 2, 84, 20, 20,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [PUMP, 1], [SENSOR, 1], [RING, 1]]],
		['hv_indoor_fluid_port_out', 'new_horizoncore:hv_indoor_fluid_port_out', 2, 84, 20, 20,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [PUMP, 1], [EMIT, 1], [RING, 1]]],
		['hv_indoor_chemical_port_in', 'new_horizoncore:hv_indoor_chemical_port_in', 2, 96, 25, 30,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [TANK, 1], [SENSOR, 1], [RING, 1]]],
		['hv_indoor_chemical_port_out', 'new_horizoncore:hv_indoor_chemical_port_out', 2, 96, 25, 30,
			[[CASING, 1], [PLATE, 2], [TERM, 1], [TANK, 1], [EMIT, 1], [RING, 1]]]
	]

	var done = 0
	var failed = []
	TABLE.forEach(function (row) {
		var rid = row[0], out = row[1], n = row[2], time = row[3], solder = row[4], tfe = row[5], items = row[6]
		try {
			if (items.length > 9) {
				throw '物品种类 ' + items.length + ' > 9（超出精英高端装配机槽位）'
			}
			// 只保留精英高端装配机配方：清掉高级/基础/工作台残留
			event.remove({ type: 'unbound:elite_assembling', output: out })
			event.remove({ type: 'unbound:advanced_assembling', output: out })
			event.remove({ type: 'unbound:assembling', output: out })
			event.remove({ type: 'minecraft:crafting_shaped', output: out })
			event.remove({ type: 'minecraft:crafting_shapeless', output: out })
			event.custom({
				type: 'unbound:elite_assembling',
				duration: time,
				priority: 0,
				inputs: {
					item: items.map(function (it) {
						return { content: { item: it[0], count: it[1] } }
					}),
					fluid: [{ content: { fluid: SOLDER, amount: solder } }],
					mek_chemical: [{ content: { chemical: TFE, amount: tfe } }],
					forge_energy: [{ content: FE, perTick: true }]
				},
				outputs: {
					item: [{ content: { item: out, count: n } }]
				}
			}).id('unbound:elite_assembling/' + rid)
			done++
		} catch (e) {
			failed.push(rid + ': ' + e)
		}
	})

	console.info('[HV接口] 精英高端装配机配方 ' + done + ' 条，失败 ' + failed.length)
	if (failed.length) console.warn('[HV接口] 失败：' + failed.join(' | '))
})
