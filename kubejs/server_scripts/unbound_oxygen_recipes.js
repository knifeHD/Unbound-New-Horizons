// 2026-12-19 用户定稿：氧气瓶 / 氧气罐MK1 材料替换
// 覆盖 UNBOUND 主 jar 内嵌资源包里的原配方（KubeJS 数据包优先级高于 jar data）

ServerEvents.recipes(event => {
	// ── 宇航服模块：氧气瓶 unbound:suit_tank ──────────────────
	// 原配方：  V     S=铜板  T=铜管
	//          STS
	//          SSS
	// 新配方：S=现代复合材料板  T=基础电动泵，阀门不变
	event.remove({ id: 'unbound:suit_tank' })
	event.shaped('unbound:suit_tank', [' V ', 'STS', 'SSS'], {
		V: 'unbound:valve',
		S: 'kubejs:composite_alloy_plate',
		T: 'kubejs:basic_electric_pump'
	}).id('unbound:suit_tank')

	// ── 氧气罐MK1（方块）unbound:oxygen_tank_mk1 ──────────────
	// 原配方：SVS / SKS / SCS   S=铜板  C=电路板
	// 新配方：S=现代复合材料板  C=基础电动泵，阀门与压缩机不变
	event.remove({ id: 'unbound:oxygen_tank_mk1' })
	event.shaped('unbound:oxygen_tank_mk1', ['SVS', 'SKS', 'SCS'], {
		S: 'kubejs:composite_alloy_plate',
		V: 'unbound:valve',
		K: 'unbound:compressor',
		C: 'kubejs:basic_electric_pump'
	}).id('unbound:oxygen_tank_mk1')
})
