// ============================================================
// 火箭组装车间（new_horizoncore:rocket_assembly_workshop）· 本体与内部设备配方
//   2026-12-27：车间「火箭组装」配方（type: new_horizoncore:rocket_assembly）由用户后续自己写，
//   本文件只保留车间主控 + 机械臂/传送带/焊枪的配方。
//   用户定稿（2026-12-27 09:24）：所有相关合成配方必须用「精英高端部件 + 718 合金板」。
//   统一走精英高端装配机 unbound:elite_assembling（1408 FE/t + 液态焊锡）。
//   2026-12-27 09:45 用户指定：
//     · 机械臂 = 编程电路 #7（+ 2× 精英芯片处理核心 unbound:elite_chip_core）
//     · 焊枪   = 编程电路 #8（+ 1× 精英高端发射器 new_horizoncore:elite_emitter）
//     · 传送带 = 编程电路 #9（+ 4× 精英高端传送带 new_horizoncore:elite_conveyor）
//     · 主控不开电路号（自动分配）；CircuitAssignments 固定号防冲突改号逻辑保证同号不互抢。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var MACHINE = 'unbound:elite_assembling'
	var FE_ASSEMBLE = 1408
	var S = 'kubejs:liquid_solder'
	var C718 = 'new_horizoncore:common_alloy718_casing'   // 通用 镍铌基塔（718）合金机壳
	var F718 = 'new_horizoncore:alloy718_casing_frame'    // 镍铌基塔（718）合金机壳框架
	var PLATE718 = 'kubejs:alloy_718_plate'               // 镍铌基塔（718）合金板
	var COIL = 'new_horizoncore:extreme_hv_coil'          // 极高压线圈
	var MOTOR = 'new_horizoncore:elite_motor'             // 精英高端马达
	var SENSOR = 'new_horizoncore:elite_sensor'           // 精英高端传感器
	var ARM = 'new_horizoncore:elite_robot_arm'           // 精英高端机械臂
	var PISTON = 'new_horizoncore:elite_piston'           // 精英高端活塞
	var FIELD = 'new_horizoncore:elite_field_generator'   // 精英高端立场发生器
	var CHIP = 'unbound:elite_chip_core'                  // 精英芯片处理核心
	var EMIT = 'new_horizoncore:elite_emitter'            // 精英高端发射器
	var BELT = 'new_horizoncore:elite_conveyor'           // 精英高端传送带

	// [id, 产物, 数量, 时长, 焊锡mB, [[材料,数量]...], 编程电路号(0=自动)]
	var ITEMS = [
		// 组装机械臂（电路 #7）：718 板本体 + 精英机械臂 + 双精英马达 + 精英传感器 + 2 精英芯片处理核心 + 极高压线圈
		['rocket_assembly_arm', 'new_horizoncore:rocket_assembly_arm', 1, 220, 40,
			[[PLATE718, 3], [ARM, 1], [MOTOR, 2], [SENSOR, 1], [CHIP, 2], [COIL, 2]], 7],
		// 组装传送带 ×2（电路 #9）：718 板机架 + 双精英马达 + 双精英活塞 + 精英传感器 + 4 精英高端传送带 + 极高压线圈
		['rocket_assembly_conveyor', 'new_horizoncore:rocket_assembly_conveyor', 2, 180, 30,
			[[PLATE718, 4], [MOTOR, 2], [PISTON, 2], [SENSOR, 1], [BELT, 4], [COIL, 1]], 9],
		// 焊枪 ×2（电路 #8）：718 板底座 + 精英机械臂 + 精英立场发生器 + 精英传感器 + 精英高端发射器 + 极高压线圈
		['rocket_assembly_welder', 'new_horizoncore:rocket_assembly_welder', 2, 200, 40,
			[[PLATE718, 4], [ARM, 1], [FIELD, 1], [SENSOR, 1], [EMIT, 1], [COIL, 2]], 8],
		// 火箭组装车间主控（自动电路号）：718 机壳×4 + 718 框架×4 + 718 板×8 + 精英机械臂×2 + 精英传感器×2 + 精英立场发生器 + 极高压线圈×4
		['rocket_assembly_workshop', 'new_horizoncore:rocket_assembly_workshop', 1, 480, 120,
			[[C718, 4], [F718, 4], [PLATE718, 8], [ARM, 2], [SENSOR, 2], [FIELD, 1], [COIL, 4]], 0]
	]
	var done = 0
	ITEMS.forEach(function (row) {
		var rid = row[0], out = row[1], n = row[2], time = row[3], solder = row[4], mats = row[5], circuit = row[6]
		try {
			event.remove({ type: MACHINE, output: out })
			event.remove({ type: 'unbound:advanced_assembling', output: out })
			event.remove({ type: 'minecraft:crafting_shaped', output: out })
			event.remove({ type: 'minecraft:crafting_shapeless', output: out })
			var rec = {
				type: MACHINE,
				duration: time,
				priority: 0,
				inputs: {
					item: mats.map(function (it) {
						return { content: it[0].charAt(0) === '#' ? { tag: String(it[0]).substring(1), count: it[1] } : { item: it[0], count: it[1] } }
					}),
					fluid: [{ content: { fluid: S, amount: solder } }],
					forge_energy: [{ content: FE_ASSEMBLE, perTick: true }]
				},
				outputs: { item: [{ content: { item: out, count: n } }] }
			}
			if (circuit) {
				rec.data = { nh_circuit: circuit }
			}
			event.custom(rec).id('unbound:elite_assembling/' + rid)
			done++
		} catch (e) {
			console.error('[火箭组装车间] 本体配方失败 ' + rid + ': ' + e)
		}
	})
	console.info('[火箭组装车间] 本体/设备配方 ' + done + '/' + ITEMS.length + ' 条（精英高端装配机 1408 FE/t，精英部件 + 718 板）；电路：机械臂#7 / 焊枪#8 / 传送带#9 / 主控自动；组装配方 type=new_horizoncore:rocket_assembly 留给用户自写')
})
