// 2026-12-19 用户定稿：宇航服架 / 冷却模块捕获冰变体 / 空气再生器吸收器变体材料替换
// 覆盖 UNBOUND 主 jar 内嵌资源包里的原配方

ServerEvents.recipes(event => {
	// ── 宇航服架 Mk1 unbound:suit_station_mk1 ─────────────────
	// 原配方：PVP / TKT / PWP，T=铜管
	// 新配方：T=基础机械臂，其余不变
	event.remove({ id: 'unbound:suit_station_mk1' })
	event.shaped('unbound:suit_station_mk1', ['PVP', 'TKT', 'PWP'], {
		P: 'unbound:hull_plate',
		V: 'unbound:valve',
		T: 'kubejs:basic_mechanical_arm',
		K: 'unbound:compressor',
		W: 'unbound:wiring'
	}).id('unbound:suit_station_mk1')

	// ── 冷却模块（捕获冰变体）unbound:suit_cooler_from_captive_ice ──
	// 原配方：SIS / WKW / SCS，S=铜板，I=捕获冰，产出 2 个
	// 新配方：S=现代复合材料板；捕获冰按用户要求保留（浮冰那条已改 MEK 电解核心）
	event.remove({ id: 'unbound:suit_cooler_from_captive_ice' })
	event.shaped('2x unbound:suit_cooler', ['SIS', 'WKW', 'SCS'], {
		S: 'kubejs:composite_alloy_plate',
		I: 'unbound:captive_ice',
		W: 'unbound:wiring',
		K: 'unbound:compressor',
		C: '#c:circuits/lv'
	}).id('unbound:suit_cooler_from_captive_ice')

	// ── 空气再生器（吸收器变体）unbound:suit_recycler_from_absorber ──
	// 原配方：SFS / FLF / SCS，S=铜板，C=电路板
	// 新配方：S=现代复合材料板，C=T1 电路芯片标签；空气滤网与硒碲矿不变
	event.remove({ id: 'unbound:suit_recycler_from_absorber' })
	event.shaped('unbound:suit_recycler', ['SFS', 'FLF', 'SCS'], {
		S: 'kubejs:composite_alloy_plate',
		F: 'unbound:air_filter',
		L: 'unbound:selenite_shard',
		C: '#c:circuits/lv'
	}).id('unbound:suit_recycler_from_absorber')
})
