// ============================================================
// MEK 精英工厂重排（2026-12-26 用户定稿）
//
//   对象：精英提纯 / 粉碎 / 富集 / 熔炼 / 灌注工厂
//        mekanism:elite_purifying_factory / elite_crushing_factory /
//        elite_enriching_factory / elite_smelting_factory /
//        elite_infusing_factory
//
//   摆法完全沿用高级工厂（unbound_mek_retrofit.js ②-2）的 ACB/IPJ/DCE：
//        A B D E 四角 → 精英高端部件（按工厂类型差异化，与高级一一对应）
//        C        上下中 → 精英电路芯片 ltxi:t3_circuit
//        I J      左右中 → 原子合金 #mekanism:alloys/atomic
//                         （提纯工厂定制为精英高端泵×2，以与粉碎区分；
//                           灌注工厂 2026-12-26 用户定稿：改为 718 合金锭 kubejs:alloy_718×2）
//        P        中心   → 精英高端机器外壳 new_horizoncore:elite_high_casing
//
//   高级 → 精英 材料映射：
//        高级传送带/泵/活塞 → 精英高端传送带/泵/活塞（new_horizoncore:elite_*）
//        高级电路芯片       → 精英电路芯片 ltxi:t3_circuit
//        强化合金           → 原子合金（#mekanism:alloys/atomic）
//        高级现代化外壳     → 精英高端机器外壳 new_horizoncore:elite_high_casing
//        钛板（高级熔炼工厂四角）→ 石墨烯线 kubejs:graphene_wire×2
//          （精英高端体系没有板类部件，沿用精英高端机器配方里「钛板 → 石墨烯线」的替换口径）
//        高级机械臂 → 精英高端机械臂 new_horizoncore:elite_robot_arm（灌注工厂）
//        高级化学品储罐 → 精英化学品储罐 mekanism:elite_chemical_tank（灌注工厂）
//
//   不动的工厂：化学氧化/压缩/注射/锯木/组合 仍走原版配方。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var CASING = 'new_horizoncore:elite_high_casing'   // 精英高端机器外壳
	var CIRC = 'ltxi:t3_circuit'                        // 精英电路芯片
	var ATOMIC = '#mekanism:alloys/atomic'              // 原子合金
	var BELT = 'new_horizoncore:elite_conveyor'         // 精英高端传送带
	var PISTON = 'new_horizoncore:elite_piston'         // 精英高端电动活塞
	var PUMP = 'new_horizoncore:elite_pump'             // 精英高端电动泵
	var ARM = 'new_horizoncore:elite_robot_arm'         // 精英高端机械臂
	var TANK = 'mekanism:elite_chemical_tank'           // 精英化学品储罐
	var INGOT718 = 'kubejs:alloy_718'                   // 沉淀硬化型镍基高温合金（718 合金锭）
	var WIRE = 'kubejs:graphene_wire'                   // 石墨烯线（对应高级版钛板）

	// [产物尾段, 原配方尾段, 四角件 [A,B,D,E], (可选)左右中 [I,J]]
	var ELITE_FACTORIES = [
		['elite_crushing_factory', 'crushing', [BELT, BELT, PISTON, PISTON]],
		['elite_enriching_factory', 'enriching', [PUMP, PUMP, PISTON, BELT]],
		['elite_smelting_factory', 'smelting', [BELT, BELT, WIRE, WIRE]],
		['elite_infusing_factory', 'infusing', [ARM, PUMP, BELT, TANK], [INGOT718, INGOT718]],   // 左右中：718 合金锭×2
		['elite_purifying_factory', 'purifying', [BELT, BELT, PISTON, PISTON], [PUMP, PUMP]]
	]

	var done = 0
	var failed = []
	ELITE_FACTORIES.forEach(function (f) {
		var output = 'mekanism:' + f[0]
		var corner = f[2]
		var sides = f[3] || [ATOMIC, ATOMIC]
		try {
			event.remove({ id: 'mekanism:factory/elite/' + f[1] })
			event.remove({ output: output })
			event.custom({
				type: 'mekanism:mek_data',
				category: 'misc',
				key: {
					A: { item: corner[0] },
					B: { item: corner[1] },
					D: { item: corner[2] },
					E: { item: corner[3] },
					C: { item: CIRC },
					I: sides[0].charAt(0) === '#' ? { tag: sides[0].substring(1) } : { item: sides[0] },
					J: sides[1].charAt(0) === '#' ? { tag: sides[1].substring(1) } : { item: sides[1] },
					P: { item: CASING }
				},
				pattern: ['ACB', 'IPJ', 'DCE'],
				result: { count: 1, id: output }
			}).id('unbound:factory/' + f[0])
			done++
		} catch (e) {
			failed.push(f[0] + ' :: ' + e)
		}
	})

	console.info('[MEK精英工厂] 重排 ' + done + '/' + ELITE_FACTORIES.length +
		'（ACB/IPJ/DCE：精英高端部件 + 精英外壳 + 精英电路芯片 + 原子合金；提纯左右中=精英泵×2；熔炼四角=石墨烯线×2）')
	if (failed.length) console.error('[MEK精英工厂] 失败：' + failed.join(' | '))
})
