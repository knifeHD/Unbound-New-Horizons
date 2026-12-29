// ============================================================
// EIO 储罐封禁（server，/reload 热更新）
// 2026-12-26 用户指定：删除 EIO 流体储罐 / 加压流体储罐 的全部配方
//   · enderio:fluid_tank             流体储罐
//   · enderio:pressurized_fluid_tank 加压流体储罐
// 原版共有 4 条：
//   · fluid_tank / pressurized_fluid_tank（工作台有序合成）
//   · erase_fluid_tank / erase_pressurized_fluid_tank（无序"还原"，产物同样是储罐本体）
// ============================================================
ServerEvents.recipes(event => {
	var TANKS = {
		'enderio:fluid_tank': '流体储罐',
		'enderio:pressurized_fluid_tank': '加压流体储罐'
	}

	// 已知配方 id 兜底（按产物删除之外再按 id 精确补刀）
	var KNOWN_IDS = [
		'enderio:fluid_tank',
		'enderio:pressurized_fluid_tank',
		'enderio:erase_fluid_tank',
		'enderio:erase_pressurized_fluid_tank'
	]
	KNOWN_IDS.forEach(function (id) {
		try { event.remove({ id: id }) } catch (e) { }
	})

	var report = []
	Object.keys(TANKS).forEach(function (output) {
		var before = 0
		try {
			event.forEachRecipe({ output: output }, function () { before++ })
		} catch (e) { }
		event.remove({ output: output })
		var after = 0
		try {
			event.forEachRecipe({ output: output }, function () { after++ })
		} catch (e) { }
		report.push(TANKS[output] + ' 删前' + before + '→删后' + after)
	})
	console.info('[EIO储罐封禁] 配方清点：' + report.join('，'))
})
