// ============================================================
// 删除 IE 全部「蓄电池」的合成配方（2026-11-24 用户要求）
//   immersiveengineering:capacitor_lv   低压蓄电池
//   immersiveengineering:capacitor_mv   中压蓄电池
//   immersiveengineering:capacitor_hv   高压蓄电池
//   （创造蓄电池 capacitor_creative 本来就没有合成配方，无需处理）
//   只删配方：方块本体、已放置的蓄电池、容量与充放电逻辑全部保留
//   ⚠ 连带影响（2026-12-18 用户指令已一并处理，见第 2 节）：
//       磁轨炮 railgun、特斯拉线圈 tesla_coil 都以高压蓄电池为材料，
//       现连同「微型特斯拉线圈」一起删除配方，避免留下死配方。
// ============================================================
ServerEvents.recipes(event => {

	;[
		'immersiveengineering:crafting/capacitor_lv',
		'immersiveengineering:crafting/capacitor_mv',
		'immersiveengineering:crafting/capacitor_hv'
	].forEach(function (id) {
		event.remove({ id: id })
	})

	console.info('[Unbound/IE蓄电池] 已删除 低/中/高压蓄电池 三条合成配方')

	// --------------------------------------------------------
	// 2) 2026-12-18 用户指令：删除特斯拉线圈 ×2 与 IE 磁轨炮配方
	//    原以高压蓄电池为材料，HV 配方删除后这两个会变死配方，一并删掉。
	//    · immersiveengineering:tesla_coil                  特斯拉线圈（方块本体）
	//    · immersiveengineering:toolupgrade_powerpack_tesla  微型特斯拉线圈（电力背包升级）
	//    · immersiveengineering:railgun                      IE 磁轨炮
	//    id + output 双删兜底（防止任何来源残留）
	// --------------------------------------------------------
	var ieTeslaRailgun = [
		'immersiveengineering:tesla_coil',
		'immersiveengineering:toolupgrade_powerpack_tesla',
		'immersiveengineering:railgun'
	]
	ieTeslaRailgun.forEach(function (item) {
		event.remove({ output: item })
		event.remove({ id: 'immersiveengineering:crafting/' + item.split(':')[1] })
	})
	console.info('[Unbound/IE] 已删除 特斯拉线圈×2（本体/微型）+ 磁轨炮 配方')
})
