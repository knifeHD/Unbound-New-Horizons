// ─────────────────────────────────────────────────────────────────────
//  UNBOUND-新视野：工具页 —— 四质感机械扳手合成配方（2026-12-12）
//
//  摆位（用户截图定稿，5 块对应材料的板，阶梯形）：
//      [空][板][板]
//      [空][板][板]
//      [板][空][空]
//  即原截图里「染料」与「红石粉」两格也一并改成同种板。
//
//  材料对应（2026-12-20 用户定稿：四把扳手统一工作台 5 板阶梯摆位）：
//    铜机械扳手          → 铜板   #c:plates/copper（含 IE 铜板）     [工作台]
//    钢机械扳手          → 钢板   #c:plates/steel （含 IE 钢板）     [工作台]
//    现代化复合材料合金扳手 → 复合合金板 kubejs:composite_alloy_plate  [工作台]
//    钛扳手              → 钛板   kubejs:titanium_plate              [工作台]
//
//  物品本体由 COREMOD（new_horizoncore）注册，创造页 new_horizoncore:tools。
// ─────────────────────────────────────────────────────────────────────
ServerEvents.recipes(event => {
	const PATTERN = [
		' PP',
		' PP',
		'P  '
	]

	// 铜机械扳手
	event.shaped('new_horizoncore:copper_wrench', PATTERN, {
		P: '#c:plates/copper'
	}).id('new_horizoncore:wrench/copper')

	// 钢机械扳手
	event.shaped('new_horizoncore:steel_wrench', PATTERN, {
		P: '#c:plates/steel'
	}).id('new_horizoncore:wrench/steel')

	// 现代化复合材料合金扳手 + 钛扳手（2026-12-20 从装配机改回工作台，摆位同铜/钢扳手）
	const CRAFT_WRENCH = [
		{ plate: 'kubejs:composite_alloy_plate', out: 'new_horizoncore:composite_alloy_wrench', id: 'new_horizoncore:wrench/composite_alloy' },
		{ plate: 'kubejs:titanium_plate',        out: 'new_horizoncore:titanium_wrench',        id: 'new_horizoncore:wrench/titanium' }
	]
	CRAFT_WRENCH.forEach(w => {
		// 先删旧配方（同一次 reload 内清掉可能的旧工作台/装配机配方）
		event.remove({ output: w.out })
		event.shaped(w.out, PATTERN, {
			P: w.plate
		}).id(w.id)
	})

	console.info('[工具页] 四把扳手统一工作台 5 板阶梯摆位：铜/钢/复合合金/钛')
})
