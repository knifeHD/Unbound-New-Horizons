// ============================================================
// 质子号 · 火箭组装车间配方（2026-12-27 用户定稿；引擎三级 + 箭体七件）
//
//   配方类型：new_horizoncore:rocket_assembly（火箭组装车间 MBD2 多方块）
//   编程电路号：data.nh_circuit = N（机器面板选 N 号电路才运行，非消耗物品）
//   功率：2112 FE/t（车间功率 = 精英装配机 1408 FE/t × 1.5）
//   焊锡：kubejs:liquid_solder（mB）
//
//   物品 ID 对应：
//     喷管 unbound:nozzle / 燃烧室 unbound:combustion_chamber / 涡轮泵 unbound:turbopump / 阀门 unbound:valve
//     钛板 kubejs:titanium_plate / 718 合金板 kubejs:alloy_718_plate / 718 合金 kubejs:alloy_718
//     718 合金框架 new_horizoncore:alloy718_casing_frame
//     承压密封环 kubejs:pressure_seal_ring / 航天复合材料板 kubejs:composite_alloy_plate
//
//   引擎（1/2/3 号电路，时长 320/280/240t）：
//     1 号 一级引擎 1喷管 2钛板 4个718板 3燃烧室 3涡轮泵 2阀门 70mB
//     2 号 二级引擎 1喷管 2钛板 1框架 4个718板 2燃烧室 2涡轮泵 2阀门 65mB
//     3 号 三级引擎 1喷管 2钛板 3个718合金 1燃烧室 1涡轮泵 2阀门 1框架 50mB
//   箭体（4/5/6/7/10/12/15 号电路）：
//     4 号 一级氧化剂箱 6钛板 2个718板 1阀门 2密封环 1框架 30mB
//     5 号 一级燃料箱   6钛板 4个718板 2阀门 4密封环 1框架 35mB
//     6 号 二级箱体     2钛板 4个718板 1阀门 1密封环 1框架 25mB
//     7 号 三级箱体     6钛板 4个718板 2阀门 4密封环 1框架 25mB
//     10号 级间桁架     1框架 4个718板 30mB
//     12号 级间分离器   1框架 6个718板 1密封环 40mB
//     15号 整流罩       6钛板 4个718板 2航天复合材料板 1框架 20mB
//   载荷驾驶舱（25 号电路，800t，焊锡 3000mB）：
//     25号 质子号·核心舱（火星主舱，proton_cabin_mars）—— 参考登月火箭驾驶舱（unbound:lunar_rocket）9 件舱内件：
//       泄压阀×2、航电×1、对接口×1、SAS校准器×1、高级航天集成电脑×1、航天科研控与计算集成电脑×1、
//       集成手柄控制器×1、小型火箭推进器×4、乘客座椅×3、载人舱室外壳×1，
//       另加 718 合金板×8、718 合金框架×1、航天级复合合金材料板(unbound:hull_plate)×4
//   火星载荷舱段（30 号电路，500t，焊锡 2000mB，产出 2 个）：
//     30号 质子号·火星载荷舱段（proton_payload_mars）：MEK太阳能板×1、718合金框架×1、钛板×6、718合金板×4、
//       小型火箭推进器×1、LTX聚合物条(ltxi:polymer_ingot)×4、焊锡 2B
//   发射台部件（26/27/28 号电路）：
//     26号 中央脐带板 proton_pad_umbilical：718合金板×4、钛板×3、隔热瓦×6、焊锡10mB
//     26号 发射台板 proton_pad：718合金板×6、钛板×2、隔热瓦×3、航天级复合合金材料板(unbound:hull_plate)×2、焊锡10mB
//     27号 发射台夹臂 proton_pad_arm：精英高端机械臂×1、质子号发射台板×1、隔热瓦×3、焊锡10mB
//     28号 火箭支撑塔 proton_support_tower：718合金框架×1、718合金板×4、焊锡25mB
// ============================================================
ServerEvents.recipes(event => {
	const TYPE = 'new_horizoncore:rocket_assembly'
	const FE = 2112 // 车间功率 = 精英装配机 1408 FE/t × 1.5
	const SOLDER = 'kubejs:liquid_solder'
	const NOZZLE = 'unbound:nozzle'
	const TI_PLATE = 'kubejs:titanium_plate'
	const PLATE718 = 'kubejs:alloy_718_plate'
	const INGOT718 = 'kubejs:alloy_718'
	const FRAME718 = 'new_horizoncore:alloy718_casing_frame'
	const HEAT_TILE = 'unbound:heat_tile'
	const ELITE_ROBOT_ARM = 'new_horizoncore:elite_robot_arm'
	const CHAMBER = 'unbound:combustion_chamber'
	const TURBOPUMP = 'unbound:turbopump'
	const VALVE = 'unbound:valve'
	const SEAL_RING = 'kubejs:pressure_seal_ring'
	const COMPOSITE_PLATE = 'kubejs:composite_alloy_plate'
	const PRESSURE_RELIEF_VALVE = 'kubejs:pressure_relief_valve'
	const AVIONICS = 'unbound:avionics'
	const DOCKING_PORT = 'kubejs:docking_port'
	const SAS_CALIBRATOR = 'kubejs:sas_calibrator'
	const ADV_INTEGRATED_COMPUTER = 'new_horizoncore:advanced_space_integrated_computer'
	const RESEARCH_COMPUTER = 'new_horizoncore:space_research_computer'
	const HANDHELD_CONTROLLER = 'kubejs:integrated_handheld_controller'
	const SMALL_THRUSTER = 'kubejs:small_rocket_thruster'
	const PASSENGER_SEAT = 'unbound:module_passenger_seat'
	const CREW_CABIN_HULL = 'kubejs:crew_cabin_hull'
	const HULL_PLATE = 'unbound:hull_plate'
	const MEK_SOLAR = 'mekanismgenerators:solar_panel'
	const LTX_POLYMER = 'ltxi:polymer_ingot'

	// [id 后缀, 产物, 时长t, 焊锡mB, 电路号, [[物品, 数量]...]]
	const RECIPES = [
		// ── 引擎（1/2/3 号电路）──
		['proton_engine_stage1', 'new_horizoncore:proton_engine_stage1', 320, 70, 1, [
			[NOZZLE, 1], [TI_PLATE, 2], [PLATE718, 4],
			[CHAMBER, 3], [TURBOPUMP, 3], [VALVE, 2]
		]],
		['proton_engine_stage2', 'new_horizoncore:proton_engine_stage2', 280, 65, 2, [
			[NOZZLE, 1], [TI_PLATE, 2], [FRAME718, 1], [PLATE718, 4],
			[CHAMBER, 2], [TURBOPUMP, 2], [VALVE, 2]
		]],
		['proton_engine_stage3', 'new_horizoncore:proton_engine_stage3', 240, 50, 3, [
			[NOZZLE, 1], [TI_PLATE, 2], [INGOT718, 3],
			[CHAMBER, 1], [TURBOPUMP, 1], [VALVE, 2], [FRAME718, 1]
		]],
		// ── 箭体箱段（4/5/6/7/10/12/15 号电路）──
		['proton_oxidizer_tank', 'new_horizoncore:proton_oxidizer_tank', 280, 30, 4, [
			[TI_PLATE, 6], [PLATE718, 2], [VALVE, 1], [SEAL_RING, 2], [FRAME718, 1]
		]],
		['proton_fuel_tank', 'new_horizoncore:proton_fuel_tank', 300, 35, 5, [
			[TI_PLATE, 6], [PLATE718, 4], [VALVE, 2], [SEAL_RING, 4], [FRAME718, 1]
		]],
		['proton_stage2', 'new_horizoncore:proton_stage2', 220, 25, 6, [
			[TI_PLATE, 2], [PLATE718, 4], [VALVE, 1], [SEAL_RING, 1], [FRAME718, 1]
		]],
		['proton_stage3', 'new_horizoncore:proton_stage3', 200, 25, 7, [
			[TI_PLATE, 6], [PLATE718, 4], [VALVE, 2], [SEAL_RING, 4], [FRAME718, 1]
		]],
		['proton_interstage_truss', 'new_horizoncore:proton_interstage_truss', 160, 30, 10, [
			[FRAME718, 1], [PLATE718, 4]
		]],
		['proton_separator', 'new_horizoncore:proton_separator', 180, 40, 12, [
			[FRAME718, 1], [PLATE718, 6], [SEAL_RING, 1]
		]],
		['proton_fairing', 'new_horizoncore:proton_fairing', 260, 20, 15, [
			[TI_PLATE, 6], [PLATE718, 4], [COMPOSITE_PLATE, 2], [FRAME718, 1]
		]],
		// ── 载荷驾驶舱（25 号电路）：参考登月火箭驾驶舱，升级电脑 + 双电脑冗余 + 三座 + 双泄压阀 ──
		['proton_cabin_mars', 'new_horizoncore:proton_cabin_mars', 800, 3000, 25, [
			[PRESSURE_RELIEF_VALVE, 2], [AVIONICS, 1], [DOCKING_PORT, 1], [SAS_CALIBRATOR, 1],
			[ADV_INTEGRATED_COMPUTER, 1], [RESEARCH_COMPUTER, 1], [HANDHELD_CONTROLLER, 1],
			[SMALL_THRUSTER, 4], [PASSENGER_SEAT, 3], [CREW_CABIN_HULL, 1],
			[PLATE718, 8], [FRAME718, 1], [HULL_PLATE, 4]
		]],
		// ── 火星载荷舱段（30 号电路）：产出 2 个 ──
		['proton_payload_mars', 'new_horizoncore:proton_payload_mars', 500, 2000, 30, [
			[MEK_SOLAR, 1], [FRAME718, 1], [TI_PLATE, 6], [PLATE718, 4],
			[SMALL_THRUSTER, 1], [LTX_POLYMER, 4]
		], 2],
		// ── 发射台部件（26/27/28 号电路）──
		['proton_pad_umbilical', 'new_horizoncore:proton_pad_umbilical', 400, 10, 26, [
			[PLATE718, 4], [TI_PLATE, 3], [HEAT_TILE, 6]
		]],
		['proton_pad', 'new_horizoncore:proton_pad', 500, 10, 26, [
			[PLATE718, 6], [TI_PLATE, 2], [HEAT_TILE, 3], [HULL_PLATE, 2]
		]],
		['proton_pad_arm', 'new_horizoncore:proton_pad_arm', 600, 10, 27, [
			[ELITE_ROBOT_ARM, 1], ['new_horizoncore:proton_pad', 1], [HEAT_TILE, 3]
		]],
		['proton_support_tower', 'new_horizoncore:proton_support_tower', 400, 25, 28, [
			[FRAME718, 1], [PLATE718, 4]
		]],
		// ── 发射台导流口格栅（17 号电路）：718板×6 + 航天复合板×8 + 隔热瓦×2 + 焊锡 50mB ──
		['proton_flame_vent', 'new_horizoncore:proton_flame_vent', 400, 50, 17, [
			[PLATE718, 6], [HULL_PLATE, 8], [HEAT_TILE, 2]
		]],
		// ── 发射台支撑点（34 号电路）：718板×3 + 航天复合板×2 + 718框架×1 + 钛板×2 + 焊锡 50mB ──
		['proton_pad_support', 'new_horizoncore:proton_pad_support', 400, 50, 34, [
			[PLATE718, 3], [HULL_PLATE, 2], [FRAME718, 1], [TI_PLATE, 2]
		]]
	]

	let ok = 0
	const failed = []
	for (const r of RECIPES) {
		// Rhino：循环体内 const/let 不按迭代建新作用域（会报 redeclaration），统一用 var
		var rid = r[0], out = r[1], time = r[2], solder = r[3], circuit = r[4], mats = r[5]
		var outCount = r[6] || 1 // 可选产出数量，缺省 1
		try {
			event.remove({ type: TYPE, output: out })
			event.remove({ type: 'minecraft:crafting_shaped', output: out })
			event.remove({ type: 'minecraft:crafting_shapeless', output: out })
			event.custom({
				type: TYPE,
				priority: 0,
				duration: time,
				inputs: {
					item: mats.map(it => ({ content: { item: it[0], count: it[1] } })),
					fluid: [{ content: { fluid: SOLDER, amount: solder } }],
					forge_energy: [{ content: FE, perTick: true }]
				},
				outputs: {
					item: [{ content: { item: out, count: outCount } }]
				},
				data: { nh_circuit: circuit }
			}).id('new_horizoncore:rocket_assembly/' + rid)
			ok++
		} catch (e) {
			failed.push(rid + ' :: ' + e)
		}
	}
	console.info('[质子号车间] 火箭组装车间配方 ' + ok + '/' + RECIPES.length + ' 条（1/2/3 引擎；4/5/6/7/10/12/15 箭体；25 驾驶舱；30 火星载荷舱段；26/27/28/17/34 发射台；2112 FE/t）')
	if (failed.length > 0) console.error('[质子号车间] 配方失败：' + failed.join(' | '))
})
