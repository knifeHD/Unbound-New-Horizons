// ============================================================
// 覆盖 Industrial Platform 模组两条原生配方（jar 数据包 data/industrial_platform/recipe/*）
// 2026-12-18 用户指令：
//   ① 工业平台 industrial_platform:platform（产出 industrial_platform:industrial_platform）
//      原 pattern ABA / CCC / CCC：A=染料(c:dyes) B=石头标签(c:stones) C=深板岩(c:deepslate)×6
//      深板岩×6 → 航天复合材料板(unbound:hull_plate)×3 + 现代复合材料板(kubejs:composite_alloy_plate)×3
//      石头标签×1 → 现代化机器外壳(kubejs:modern_machine_casing)
//   ② 平台建造站 industrial_platform:platform_builder
//      原 pattern ABA / BCB / DDD：A=染料 B=深板岩×3 C=工业平台 D=石头标签×3
//      石头标签×3 → 沉淀硬化型镍基高温合金板(kubejs:alloy_718_plate)×3
//      深板岩×3 → 钛板(kubejs:titanium_plate)×3
// 先 remove 原 ID 再同 ID 重注册。/reload 生效，不改 jar。
// ============================================================

ServerEvents.recipes(event => {
	// ① 工业平台：深板岩两行分别换成航天复合板 / 现代复合板；石头标签换现代化机器外壳
	event.remove({ id: 'industrial_platform:platform' })
	event.shaped('industrial_platform:industrial_platform', [
		'ABA',
		'HHH',
		'MMM'
	], {
		A: '#c:dyes',
		B: 'kubejs:modern_machine_casing',
		H: 'unbound:hull_plate',
		M: 'kubejs:composite_alloy_plate'
	}).id('industrial_platform:platform')
	console.info('[覆盖] 工业平台：深板岩×6→航天复合板×3+现代复合板×3，石头标签→现代化机器外壳')

	// ② 平台建造站：三块石头标签→沉淀硬化型镍基高温合金板×3，深板岩×3→钛板×3
	event.remove({ id: 'industrial_platform:platform_builder' })
	event.shaped('industrial_platform:platform_builder', [
		'ABA',
		'BCB',
		'DDD'
	], {
		A: '#c:dyes',
		B: 'kubejs:titanium_plate',
		C: 'industrial_platform:industrial_platform',
		D: 'kubejs:alloy_718_plate'
	}).id('industrial_platform:platform_builder')
	console.info('[覆盖] 平台建造站：石头标签×3→沉淀硬化型镍基高温合金板×3，深板岩×3→钛板×3')
})
