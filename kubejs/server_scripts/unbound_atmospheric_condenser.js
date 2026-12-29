// ============================================================
// 地面大气冷凝器 · 配方表（server，/reload 生效）  2026-12-28
//
//   配方类型：new_horizoncore:atmospheric_condenser
//   机器：new_horizoncore:atmospheric_condenser（5×5×7 HV 多方块，设备页）
//   玩法：只吃电，按主控编程电路选号切换气体；配方带 data.dimension，维度不符不启动。
//
//   功率/工时：配方基值 1024 FE/t、200t；HV 电源输入口默认 +1 级超频（功率×2、时长×0.5）
//             → 单个 HV 输入口实际 2048 FE/t、100t（5 秒/批）。双 HV 口再叠加。
//
//   电路编号（0 = 停机）：
//     地球 minecraft:overworld —— 1 氮 / 2 氧 / 3 氩 / 4 二氧化碳 / 5 水蒸气
//     火星 unbound:mars        —— 11 二氧化碳 / 12 氮 / 13 氩 / 14 氧 / 15 一氧化碳 / 16 水蒸气
//     金星 unbound:venus       —— 21 二氧化碳 / 22 氮 / 23 一氧化碳 / 24 氩 / 25 氙
//   ⚠ 防逃课（2026-12-28 已剔除）：氦 He、氢氟酸 HF、硫酸 H2SO4、二氧化硫 SO2、氯化氢 HCl
//     一律不抽（会绕过 MEK 核能工程 / 酸化工链），详见 tmp_atm_condenser/地面大气冷凝器_气体表_v2.md
// ============================================================
ServerEvents.recipes(event => {
	var TYPE = 'new_horizoncore:atmospheric_condenser'
	var FE = 1024
	var DURATION = 200
	var DEVICES_TAB = 'unbound:devices'

	// [id 后缀, 电路号, 维度, 输出化学品, 每批 mB]
	var RECIPES = [
		// ── 地球（1–5）──
		['earth_nitrogen',          1,  'minecraft:overworld', 'mekanismelements:nitrogen', 1000],
		['earth_oxygen',            2,  'minecraft:overworld', 'mekanism:oxygen',           260],
		['earth_argon',             3,  'minecraft:overworld', 'new_horizoncore:argon',     30],
		['earth_carbon_dioxide',    4,  'minecraft:overworld', 'new_horizoncore:carbon_dioxide', 12],
		['earth_water_vapor',       5,  'minecraft:overworld', 'mekanism:water_vapor',      60],
		// ── 火星（11–16）──
		['mars_carbon_dioxide',     11, 'unbound:mars',        'new_horizoncore:carbon_dioxide', 1000],
		['mars_nitrogen',           12, 'unbound:mars',        'mekanismelements:nitrogen', 26],
		['mars_argon',              13, 'unbound:mars',        'new_horizoncore:argon',     18],
		['mars_oxygen',             14, 'unbound:mars',        'mekanism:oxygen',           2],
		['mars_carbon_monoxide',    15, 'unbound:mars',        'new_horizoncore:carbon_monoxide', 1],
		['mars_water_vapor',        16, 'unbound:mars',        'mekanism:water_vapor',      1],
		// ── 金星（21–25）──
		['venus_carbon_dioxide',    21, 'unbound:venus',       'new_horizoncore:carbon_dioxide', 1000],
		['venus_nitrogen',          22, 'unbound:venus',       'mekanismelements:nitrogen', 35],
		['venus_carbon_monoxide',   23, 'unbound:venus',       'new_horizoncore:carbon_monoxide', 1],
		['venus_argon',             24, 'unbound:venus',       'new_horizoncore:argon',     5],
		['venus_xenon',             25, 'unbound:venus',       'mekanismelements:xenon',    1]
	]

	var ok = 0
	var failed = []
	for (var i = 0; i < RECIPES.length; i++) {
		var r = RECIPES[i]
		try {
			event.custom({
				type: TYPE,
				priority: 0,
				duration: DURATION,
				inputs: {
					forge_energy: [{ content: FE, perTick: true }]
				},
				outputs: {
					mek_chemical: [{ content: { chemical: r[3], amount: r[4] } }]
				},
				data: { nh_circuit: r[1], dimension: r[2] }
			}).id('kubejs:atmospheric_condenser/' + r[0])
			ok++
		} catch (e) {
			failed.push(r[0] + ' :: ' + e)
		}
	}
	console.info('[地面大气冷凝器] 配方 ' + ok + '/' + RECIPES.length + ' 条（地球 1-5 / 火星 11-16 / 金星 21-25；基值 1024 FE/t × HV 口超频=2048 FE/t，基值 200t→100t）')
	if (failed.length > 0) console.error('[地面大气冷凝器] 配方失败：' + failed.join(' | '))
})
