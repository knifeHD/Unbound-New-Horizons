// ============================================================
// COREMOD 八台主控方块 / 精英单方块设备 · 本体配方（2026-12-28 用户定稿）
//
//   统一走【精英高端装配机】unbound:elite_assembling（9 物品槽 + 1 流体槽 + 1 化学品槽）
//   电力 1408 FE/t，每条全部加【液态焊锡 kubejs:liquid_solder】+ 四氟乙烯化学品；
//   材料一律精英高端部件 + 718 合金板 / 718 通用机壳 / 718 合金框架 / 钛板 / 四氟乙烯片 + 精英电路芯片。
//
//   单方块两台（精英水冰熔水器 / 电力冷冻柜）各只用【1 个】精英高端机器外壳 new_horizoncore:elite_high_casing；
//   六台多方块主控用【718 通用机壳】+【718 合金框架】。
//
//   功能约束：
//     · 涉及气体（涡轮发电 / 大气冷凝 / 真空冷冻 / 尾气洗涤）→ 必带精英高端泵；
//     · 涉及生物培养（培养罐 / 培养温室）→ 必带精英高端传感器 + 高热光照器 new_horizoncore:grow_light；
//     · 涉及冷冻（工业真空冷冻机 / 电力冷冻柜）→ 必带精英高端泵 + 精英高端传感器。
//
//   编程电路（data.nh_circuit）#10–#17，八条两两不同、绝不重复：
//     #10 火箭燃料涡轮发电机   #11 地面大气冷凝机   #12 工业真空冷冻机   #13 生物培养罐
//     #14 生物培养温室         #15 尾气洗涤塔       #16 精英水冰熔水器   #17 电力冷冻柜
//     已有固定号为 #7/#8/#9（火箭组装车间）、#20（电动扳手）、#25（剪线钳/充能银线缆）、
//     #26–#33（三线辅料），本批 #10–#17 与其完全错开；
//     本批任意两条配方共享 2 种以上材料时必定不同号（实际八条全部互异），不会互抢；
//     每条配方内部 9 种物品也互不重复；脚本名 zz_ 保证晚于其它本体配方加载，
//     先 remove(output) 清空任何残留再注册，杜绝同产物双配方。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var MACHINE = 'unbound:elite_assembling'
	var FE = 1408                                          // 精英高端标准（352 × 4）
	var SOLDER = 'kubejs:liquid_solder'                    // 液态焊锡（流体槽，每条必加）
	var TFE = 'unbound:tetrafluoroethylene'                // 四氟乙烯（MEK 化学品槽）

	// ---- 外壳 / 板材 ----
	var CASE_ELITE = 'new_horizoncore:elite_high_casing'   // 精英高端机器外壳（单方块用）
	var C718 = 'new_horizoncore:common_alloy718_casing'    // 718 通用机壳
	var F718 = 'new_horizoncore:alloy718_casing_frame'     // 718 合金框架
	var P718 = 'kubejs:alloy_718_plate'                    // 718 合金板
	var TI = 'kubejs:titanium_plate'                       // 钛板
	var PTFE = 'kubejs:tetrafluoroethylene_sheet'          // 四氟乙烯片
	var TANK = 'mekanism:advanced_chemical_tank'           // 高级化学品罐（吸收液缓冲）

	// ---- 精英高端部件 / 芯片 ----
	var MOTOR = 'new_horizoncore:elite_motor'
	var PISTON = 'new_horizoncore:elite_piston'
	var PUMP = 'new_horizoncore:elite_pump'
	var SENSOR = 'new_horizoncore:elite_sensor'
	var FIELD = 'new_horizoncore:elite_field_generator'
	var COIL = 'new_horizoncore:extreme_hv_coil'           // 极高压线圈
	var CHIP = 'ltxi:t3_circuit'                           // 精英电路芯片
	var GROW = 'new_horizoncore:grow_light'                // 高热光照器（COREMOD）

	// [id 后缀, 产物, 编程电路, 时长t, 焊锡mB, 四氟乙烯mB, [[物品, 数量]...]]
	var TABLE = [
		// ── #10 火箭燃料涡轮发电机：燃气/烟气双路进气泵 + 涡轮主轴马达 + 发电线圈 ──
		['rocket_fuel_turbine_generator', 'new_horizoncore:rocket_fuel_turbine_generator', 10, 600, 120, 100,
			[[C718, 8], [F718, 4], [P718, 8], [PUMP, 2], [MOTOR, 2], [SENSOR, 1], [COIL, 4], [CHIP, 2], [PTFE, 4]]],

		// ── #11 地面大气冷凝机：多级抽气泵 + 压缩马达 + 组分传感 ──
		['atmospheric_condenser', 'new_horizoncore:atmospheric_condenser', 11, 480, 80, 80,
			[[C718, 6], [F718, 4], [P718, 6], [PUMP, 3], [MOTOR, 1], [SENSOR, 1], [COIL, 2], [CHIP, 2], [PTFE, 4]]],

		// ── #12 工业真空冷冻机：真空泵 + 真空/低温双传感 + 活塞抽真空（冷冻：泵+传感器）──
		['industrial_vacuum_freezer', 'new_horizoncore:industrial_vacuum_freezer', 12, 540, 100, 120,
			[[C718, 6], [F718, 4], [TI, 6], [PTFE, 6], [PUMP, 2], [SENSOR, 2], [PISTON, 1], [COIL, 2], [CHIP, 2]]],

		// ── #13 生物培养罐：三路传感 + 高热光照器 + 循环泵（生物：传感器+高热光照器）──
		['bio_reactor', 'new_horizoncore:bio_reactor', 13, 480, 90, 60,
			[[C718, 6], [F718, 4], [TI, 4], [PTFE, 6], [SENSOR, 3], [GROW, 2], [PUMP, 1], [COIL, 2], [CHIP, 2]]],

		// ── #14 生物培养温室：四角框架 + 高热光照阵列 + 温湿度传感（生物：传感器+高热光照器）──
		['bio_greenhouse', 'new_horizoncore:bio_greenhouse', 14, 540, 100, 60,
			[[C718, 4], [F718, 6], [TI, 4], [PTFE, 4], [GROW, 4], [SENSOR, 2], [PUMP, 1], [COIL, 2], [CHIP, 2]]],

		// ── #15 尾气洗涤塔：尾气/吸收液/净化气三泵 + 强腐蚀 PTFE 衬里 + 化学品罐 ──
		['tail_gas_scrubber', 'new_horizoncore:tail_gas_scrubber', 15, 500, 100, 120,
			[[C718, 6], [F718, 4], [TI, 4], [PTFE, 8], [PUMP, 3], [SENSOR, 1], [TANK, 1], [COIL, 2], [CHIP, 2]]],

		// ── #16 精英水冰熔水器（单方块）：仅 1 个精英高端机器外壳 + 四路送料马达 + 双路融水输出泵 ──
		['elite_ice_melter', 'new_horizoncore:elite_ice_melter', 16, 360, 60, 60,
			[[CASE_ELITE, 1], [P718, 4], [TI, 4], [PTFE, 4], [MOTOR, 2], [PUMP, 2], [SENSOR, 1], [COIL, 2], [CHIP, 2]]],

		// ── #17 电力冷冻柜（单方块）：仅 1 个精英高端机器外壳 + 双制冷泵 + 双温控传感 + 力场保温（冷冻：泵+传感器）──
		['electric_freezer', 'new_horizoncore:electric_freezer', 17, 400, 80, 100,
			[[CASE_ELITE, 1], [P718, 4], [TI, 4], [PTFE, 6], [PUMP, 2], [SENSOR, 2], [FIELD, 1], [COIL, 2], [CHIP, 2]]]
	]

	var done = 0
	var failed = []
	var seenOut = {}
	var seenCircuit = {}
	var seenId = {}
	TABLE.forEach(function (row) {
		var rid = row[0], out = row[1], circuit = row[2], time = row[3]
		var solder = row[4], tfe = row[5], items = row[6]
		try {
			// 绝对去重自检（只打日志、不 throw，避免中断整个 ServerEvents.recipes）
			var fullId = 'unbound:elite_assembling/' + rid
			var dupItem = {}
			var dupFlag = false
			for (var k = 0; k < items.length; k++) {
				if (dupItem[items[k][0]]) dupFlag = true
				dupItem[items[k][0]] = true
			}
			if (seenOut[out] || seenCircuit[circuit] || seenId[fullId] || dupFlag) {
				failed.push(rid + ' :: 重复（产物/电路/ID/材料）')
				return
			}
			seenOut[out] = true
			seenCircuit[circuit] = true
			seenId[fullId] = true
			if (items.length > 9) {
				failed.push(rid + ' :: 物品种类 ' + items.length + ' > 9')
				return
			}
			// 清掉工作台 / 其它装配线残留，保证唯一来源就是精英高端装配机
			event.remove({ output: out })
			event.custom({
				type: MACHINE,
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
					item: [{ content: { item: out, count: 1 } }]
				},
				data: { nh_circuit: circuit }
			}).id(fullId)
			done++
		} catch (e) {
			failed.push(rid + ' :: ' + e)
		}
	})

	console.info('[COREMOD八机本体] 精英高端装配机配方 ' + done + '/' + TABLE.length +
		' 条（1408 FE/t + 液态焊锡 + 四氟乙烯；电路 #10–#17 两两互异；多方块主控=718机壳/框架，单方块=精英高端机器外壳）')
	if (failed.length > 0) console.error('[COREMOD八机本体] 失败：' + failed.join(' | '))
})
