// ============================================================
// 精英高端车床 / 冲压机 / 流体固化机 / 电弧炉 / 激光切割机 本体配方（2026-12-26 用户定稿）
//
//   用户口径：
//     · 三台精英高端机器的本体配方内容、结构对齐高级款
//       （unbound_machine_recipes.js 里三条，220t / 焊锡 40mB / 352 FE·t）；
//     · 但走【高级装配机】unbound:advanced_assembling，不走工作台
//       （只有精英高端装配机保留工作台合成，见 unbound_elite_high_assembler_recipe.js）；
//     · 材料全部升为【精英高端部件】+【石墨烯线】；
//     · 配方里都直接加入【四氟乙烯】（MEK 化学品 unbound:tetrafluoroethylene，60mB）。
//
//   高级款原配方（对照）：
//     高级车床     = 高级外壳1 + 钛板4 + 高级马达2 + 高级机械臂1 + 超高压线圈1 + 高级电路芯片1
//     高级冲压机   = 高级外壳1 + 钛板4 + 高级活塞2 + 高级机械臂1 + 超高压线圈2 + 高级电路芯片1
//     高级流体固化机 = 高级外壳1 + 钛板4 + 高级泵2 + 高级传送带2 + 超高压线圈1 + 高级电路芯片1
//     高级激光切割器 = 高级外壳1 + 钛板4 + 高级发射器2 + 高级传感器1 + 超高压线圈1 + 高级电路芯片2
//     高级电弧炉     = 高级外壳1 + 钛板4 + 高级马达1 + 高级泵1 + 高级传感器1 + 超高压线圈2 + 高级电路芯片2
//   本文件升级映射：
//     高级外壳       → new_horizoncore:elite_high_casing（精英高端机器外壳）
//     钛板×4         → kubejs:graphene_wire ×4（石墨烯线）
//     高级马达/活塞/泵/传送带/机械臂 → 对应精英高端部件 new_horizoncore:elite_*
//     超高压线圈     → new_horizoncore:extreme_hv_coil（极高压线圈）
//     高级电路芯片   → ltxi:t3_circuit（精英电路芯片）
//     四氟乙烯       → 60mB（mek_chemical 输入，槽位与焊锡流体槽独立）
//
//   ⚠ 精英配方桥（zzzz_elite_high_bridge.js，文件名保证比所有 zzz_ 脚本都晚加载）会把本文件这三条
//     advanced_assembling 配方再自动派生一份给精英高端装配机（时长×0.6、功耗×4），
//     所以精英装配机同样能造这三台机器（符合「拥有全部高级装配机配方」的标准）。
//   ⚠ Rhino：forEach 回调里不用 const，统一 var。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var MACHINE = 'unbound:advanced_assembling'
	var FE = 352                 // 与高级款机器配方一致（高级装配机高精度档）
	var DURATION = 220           // 与高级款一致
	var SOLDER = 40              // 液态焊锡 mB（与高级款一致）
	var TFE = 60                 // 四氟乙烯 mB（MEK 化学品，每台都加）
	var S = 'kubejs:liquid_solder'
	var TEF = 'unbound:tetrafluoroethylene'

	var CASING = 'new_horizoncore:elite_high_casing'
	var GRAPHENE = 'kubejs:graphene_wire'
	var MOTOR = 'new_horizoncore:elite_motor'
	var PISTON = 'new_horizoncore:elite_piston'
	var PUMP = 'new_horizoncore:elite_pump'
	var BELT = 'new_horizoncore:elite_conveyor'
	var ARM = 'new_horizoncore:elite_robot_arm'
	var EMIT = 'new_horizoncore:elite_emitter'
	var SENSOR = 'new_horizoncore:elite_sensor'
	var COIL = 'new_horizoncore:extreme_hv_coil'
	var CIRC = 'ltxi:t3_circuit'

	// [配方后缀, 产物, [[物品, 数量]...]]
	var TABLE = [
		// 精英高端车床：双精英马达主轴 + 精英机械臂送料
		['elite_high_lathe', 'unbound:elite_high_lathe',
			[[CASING, 1], [GRAPHENE, 4], [MOTOR, 2], [ARM, 1], [COIL, 1], [CIRC, 1]]],

		// 精英高端冲压机：双精英活塞对压 + 精英机械臂换模
		['elite_high_press', 'unbound:elite_high_press',
			[[CASING, 1], [GRAPHENE, 4], [PISTON, 2], [ARM, 1], [COIL, 2], [CIRC, 1]]],

		// 精英高端流体固化机：双精英泵走流体/化学品双路 + 2 精英传送带换模
		['elite_high_fluid_solidifier', 'unbound:elite_high_fluid_solidifier',
			[[CASING, 1], [GRAPHENE, 4], [PUMP, 2], [BELT, 2], [COIL, 1], [CIRC, 1]]],

		// 精英高端电弧炉（2026-12-26 追加，对齐高级电弧炉）：精英马达 + 精英泵 + 精英传感器
		['elite_high_arc_furnace', 'unbound:elite_high_arc_furnace',
			[[CASING, 1], [GRAPHENE, 4], [MOTOR, 1], [PUMP, 1], [SENSOR, 1], [COIL, 2], [CIRC, 2]]],

		// 精英高端激光切割机（2026-12-26 追加，对齐高级激光切割器）：双精英发射器 + 精英传感器
		['elite_high_laser_cutter', 'unbound:elite_high_laser_cutter',
			[[CASING, 1], [GRAPHENE, 4], [EMIT, 2], [SENSOR, 1], [COIL, 1], [CIRC, 2]]],

		// ---- 2026-12-26 追加：精英高端化学机器五台（逐台对齐高级款材料，升级为精英高端部件）----
		// 精英高端旋转冷凝机（高级 220t / 40mB）：双精英泵走气液两路 + 精英机械臂换向
		['elite_high_rotary_condenser', 'unbound:elite_high_rotary_condenser',
			[[CASING, 1], [GRAPHENE, 4], [PUMP, 2], [ARM, 1], [COIL, 2], [CIRC, 2]], 220, 40],

		// 精英高端电解分离器（高级 260t / 60mB）：双精英泵 + 双精英传感器稳流
		['elite_high_electrolyzer', 'unbound:elite_high_electrolyzer',
			[[CASING, 1], [GRAPHENE, 4], [PUMP, 2], [SENSOR, 2], [COIL, 2], [CIRC, 2]], 260, 60],

		// 精英高端化学氧化机（高级 260t / 60mB）：八种精英部件各一、不重复
		['elite_high_chemical_oxidizer', 'unbound:elite_high_chemical_oxidizer',
			[[CASING, 1], [GRAPHENE, 4], [PUMP, 1], [MOTOR, 1], [ARM, 1], [SENSOR, 1], [COIL, 1], [CIRC, 1]], 260, 60],

		// 精英高端化学加压室（高级 260t / 60mB）：八种精英部件各一、不重复（活塞加压）
		['elite_high_pressurized_chamber', 'unbound:elite_high_pressurized_chamber',
			[[CASING, 1], [GRAPHENE, 4], [PUMP, 1], [MOTOR, 1], [PISTON, 1], [SENSOR, 1], [COIL, 1], [CIRC, 1]], 260, 60],

		// 精英高端灌装机（高级 240t / 40mB）：双精英泵 + 双精英传送带 + 精英传感器计量
		['elite_high_filling_machine', 'unbound:elite_high_filling_machine',
			[[CASING, 1], [GRAPHENE, 4], [PUMP, 2], [BELT, 2], [SENSOR, 1], [COIL, 1], [CIRC, 1]], 240, 40]
	]

	var done = 0
	var failed = []
	TABLE.forEach(function (row) {
		var rid = row[0], out = row[1], items = row[2]
		var dur = row[3] || DURATION
		var solder = row[4] || SOLDER
		try {
			event.remove({ type: 'unbound:advanced_assembling', output: out })
			event.remove({ type: 'unbound:elite_assembling', output: out })
			event.remove({ type: 'minecraft:crafting_shaped', output: out })
			event.remove({ type: 'minecraft:crafting_shapeless', output: out })

			event.custom({
				type: MACHINE,
				duration: dur,
				priority: 0,
				inputs: {
					item: items.map(function (it) {
						return { content: { item: it[0], count: it[1] } }
					}),
					fluid: [{ content: { fluid: S, amount: solder } }],
					mek_chemical: [{ content: { chemical: TEF, amount: TFE } }],
					forge_energy: [{ content: FE, perTick: true }]
				},
				outputs: {
					item: [{ content: { item: out, count: 1 } }]
				}
			}).id('unbound:advanced_assembling/' + rid)

			done++
		} catch (e) {
			failed.push(rid + ' :: ' + e)
		}
	})

	console.info('[精英高端机器] 高级装配机本体配方 ' + done + '/' + TABLE.length +
		'（精英高端外壳 + 石墨烯线×4 + 精英马达/活塞/泵/传送带/机械臂/发射器/传感器 + 极高压线圈 + 精英电路芯片；' +
		'每台另加四氟乙烯 ' + TFE + 'mB，焊锡/时长默认 ' + SOLDER + 'mB / ' + DURATION + 't，化学机器逐台对齐高级款）')
	if (failed.length) console.error('[精英高端机器] 失败：' + failed.join(' | '))
})
