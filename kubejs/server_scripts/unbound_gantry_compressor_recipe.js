// ============================================================
// 覆盖 UNBOUND 四条原生配方（jar 数据包 unbound:recipe/*），仅替换指定材料。
// 2026-12-06 用户指令：
//   ① 加注塔 MK1   unbound:launch_gantry_mk1  : 电路板 → LTX电路芯片(ltxi:t1_circuit)
//   ② UNBOUND压缩机 unbound:compressor         : 铜板   → 现代复合材料板(kubejs:composite_alloy_plate)
//   ③ 充电塔 MK1   unbound:charging_gantry_mk1 : 电路板 → LTX电路芯片(ltxi:t1_circuit)
//                                                空电池 → MEK能量板(mekanism:energy_tablet)
// 2026-12-18 用户指令：
//   ① 加注塔 MK1：铜管×2 → 基础电动泵(kubejs:basic_electric_pump)；
//                 航天级复合合金材料板(unbound:hull_plate)×4 中 ×2 → 现代化机器外壳(kubejs:modern_machine_casing)
//   ③ 充电塔 MK1：同上，航天级复合合金材料板×4 中 ×2 → 现代化机器外壳（充电塔原配方无铜管）
//   ④ 更衣台     unbound:dressing_table       ：铜管×2 → 基础机械臂(kubejs:basic_mechanical_arm)；
//                 航天级复合合金材料板×3 中 ×2 → 基础传送带(kubejs:basic_conveyor_belt)
// 原配方从 jar 内 META-INF/jarjar/unbound_pack.jar 逐字提取，pattern/key 完全照抄，
// 只换上述材料；每条先 remove 旧 ID 再同 ID 重注册。/reload 生效，不改 jar。
// ============================================================

ServerEvents.recipes(event => {
	// ① 加注塔 MK1：原 pattern TVT / PKP / PCP
	//    原 key: T=铜管 V=阀 P=船体板 K=压缩机 C=电路板(unbound:circuit_board)
	//    12-18：T 铜管×2 → 基础电动泵；中行两侧 P 复合板×2 → 现代化机器外壳（外壳包住压缩机）
	event.remove({ id: 'unbound:launch_gantry_mk1' })
	event.shaped('unbound:launch_gantry_mk1', [
		'TVT',
		'AKA',
		'PCP'
	], {
		T: 'kubejs:basic_electric_pump',
		V: 'unbound:valve',
		A: 'kubejs:modern_machine_casing',
		P: 'unbound:hull_plate',
		K: 'unbound:compressor',
		C: '#c:circuits/lv'
	})
	console.info('[覆盖] 加注塔MK1：铜管×2→基础电动泵，复合板×2→现代化机器外壳')

	// ② UNBOUND 压缩机：2026-12-18 用户定稿
	//    原 pattern T / GVG / S（T=铜管 G=铜齿轮 V=阀 S=铜板）
	//    新：铜管 → 基础电动泵；顶排补 2 个基础电动马达
	//    pattern MTM / GVG /  S  （M=基础电动马达，T=基础电动泵）
	event.remove({ output: 'unbound:compressor' })
	event.shaped('unbound:compressor', [
		'MTM',
		'GVG',
		' S '
	], {
		M: 'kubejs:basic_electric_motor',
		T: 'kubejs:basic_electric_pump',
		G: 'unbound:copper_gear',
		V: 'unbound:valve',
		S: 'kubejs:composite_alloy_plate'
	})
	console.info('[覆盖] UNBOUND压缩机：铜管→基础电动泵 + 基础电动马达×2')

	// ③ 充电塔 MK1：原 pattern WBW / PWP / PCP
	//    原 key: W=线路 B=电池(unbound:battery) P=船体板 C=电路板(unbound:circuit_board)
	//    12-18：中行两侧 P 复合板×2 → 现代化机器外壳（原配方无铜管，故不涉及泵）
	event.remove({ id: 'unbound:charging_gantry_mk1' })
	event.shaped('unbound:charging_gantry_mk1', [
		'WBW',
		'AWA',
		'PCP'
	], {
		W: 'unbound:wiring',
		B: 'mekanism:energy_tablet',
		A: 'kubejs:modern_machine_casing',
		P: 'unbound:hull_plate',
		C: '#c:circuits/lv'
	})
	console.info('[覆盖] 充电塔MK1：电路板→LTX电路芯片，空电池→MEK能量板，复合板×2→现代化机器外壳')

	// ④ 更衣台：原 pattern GWG / TLT / PPP
	//    原 key: G=铜齿轮(unbound:copper_gear) W=空间站舷窗(unbound:station_window)
	//            T=铜管(unbound:copper_tube) L=线路(unbound:wiring) P=船体板(unbound:hull_plate)
	//    12-18：T 铜管×2 → 基础机械臂；底行两侧 P 复合板×2 → 基础传送带（中间保留 1 块复合板）
	event.remove({ id: 'unbound:dressing_table' })
	event.shaped('unbound:dressing_table', [
		'GWG',
		'MLM',
		'BPB'
	], {
		G: 'unbound:copper_gear',
		W: 'unbound:station_window',
		M: 'kubejs:basic_mechanical_arm',
		L: 'unbound:wiring',
		B: 'kubejs:basic_conveyor_belt',
		P: 'unbound:hull_plate'
	})
	console.info('[覆盖] 更衣台：铜管×2→基础机械臂，复合板×2→基础传送带')
})
