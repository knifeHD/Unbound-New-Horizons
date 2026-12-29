// ============================================================
// 终极高端机器外壳 / 5N 合金框架 / 通用 5N 复合合金机壳 / 4倍并行仓室 / 转底炉 · 精英装配机配方（2026-12-29）
//
//   统一走精英高端装配机 unbound:elite_assembling，1408 FE/t（352×4 精英高端标准），
//   单流体槽吃液态焊锡 kubejs:liquid_solder；对齐 unbound_alloy718_casing_recipes.js 写法。
//   纯 server 脚本，/reload 生效。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var MACHINE = 'unbound:elite_assembling'
	var FE = 1408                                   // 352 × 4（精英高端标准）
	var SOLDER = 'kubejs:liquid_solder'
	var N = 'new_horizoncore:'

	var PLATE = N + '5n_composite_alloy_plate'      // 5N 复合合金板
	var ROD = N + '5n_composite_alloy_rod'          // 5N 复合合金杆
	var FRAME = N + '5n_composite_alloy_frame'      // 5N 复合合金框架
	var CASING = N + 'common_5n_composite_alloy_casing'  // 通用 5N 复合合金机壳
	var ULT = N + 'ultimate_high_casing'            // 终极高端机器外壳
	var SHIELD = N + 'ultra_heat_shield_plate'      // 超强耐热盾板材
	var UCAB = 'mekanism:ultimate_thermodynamic_conductor'  // MEK 终极热导线缆
	var CHIP = 'unbound:elite_chip_core'                    // 精英芯片处理核心
	var SENSOR = 'new_horizoncore:elite_sensor'             // 精英高端传感器
	var EMITTER = 'new_horizoncore:elite_emitter'           // 精英高端发射器
	var ARM = 'new_horizoncore:elite_robot_arm'             // 精英高端机械臂
	var BELT = 'new_horizoncore:elite_conveyor'             // 精英高端传送带
	var CPU = N + 'advanced_computer_cpu'                   // 高级电脑 CPU
	var MB = N + 'advanced_computer_motherboard'            // 高级电脑主板
	var CHAMBER = N + 'parallel_chamber_4x'                 // 4倍并行仓室（通用接口）
	var RFH = N + 'rotary_hearth_furnace'                   // 转底炉主控

	// 电路编号（data.nh_circuit，unbound:elite_assembling 内显式号彼此互异，
	//   且避开现有固定号 #7–#17 / #20 / #25–#33，由 CircuitAssignments 防冲突改号兜底）
	// [id 后缀, 产物, 时长t, 焊锡mB, [[物品, 数量]...], 电路号]
	var TABLE = [
		// 终极高端机器外壳：6×5N复合板 + 1×5N合金框架 + 2×MEK终极热导线缆 + 5×超强耐热盾板材 + 1B焊锡
		['ultimate_high_casing', ULT, 180, 1000,
			[[PLATE, 6], [FRAME, 1], [UCAB, 2], [SHIELD, 5]], 18],

		// 5N 合金框架：12×5N合金杆 + 300mB焊锡
		['5n_composite_alloy_frame', FRAME, 120, 300,
			[[ROD, 12]], 19],

		// 通用 5N 复合合金机壳：1×5N合金框架 + 6×5N合金板 + 1B焊锡
		['common_5n_composite_alloy_casing', CASING, 140, 1000,
			[[FRAME, 1], [PLATE, 6]], 21],

		// 4倍并行仓室：1×5N通用机壳 + 4×精英芯片处理核心 + 6×MEK终极热导线缆
		//              + 3×精英传感器 + 3×精英发射器 + 2×精英机械臂 + 1B焊锡
		['parallel_chamber_4x', CHAMBER, 200, 1000,
			[[CASING, 1], [CHIP, 4], [UCAB, 6], [SENSOR, 3], [EMITTER, 3], [ARM, 2]], 22],

		// 转底炉：3×5N通用机壳 + 6×精英芯片处理核心 + 8×超强耐热盾板材 + 4×精英机械臂
		//         + 2×精英传送带 + 2×精英传感器 + 1×高级电脑CPU + 1×高级电脑主板 + 1B焊锡
		['rotary_hearth_furnace', RFH, 240, 1000,
			[[CASING, 3], [CHIP, 6], [SHIELD, 8], [ARM, 4], [BELT, 2],
				[SENSOR, 2], [CPU, 1], [MB, 1]], 34]
	]

	var done = 0
	var failed = []
	TABLE.forEach(function (row) {
		var rid = row[0], out = row[1], time = row[2], solder = row[3], items = row[4], circuit = row[5]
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
					item: [{ content: { item: out, count: 1 } }]
				}
			}).id(MACHINE + '/' + rid)
			done++
		} catch (e) {
			failed.push(rid + ' :: ' + e)
		}
	})

	console.info('[5N机壳] 精英高端装配机 ' + done + '/' + TABLE.length +
		' 条（终极高端机器外壳 / 5N合金框架 / 通用5N机壳 / 4倍并行仓室 / 转底炉；' + FE + ' FE/t）')
	if (failed.length) console.error('[5N机壳] 失败：' + failed.join(' | '))
})
