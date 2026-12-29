// ============================================================
// 精英高端机器 配方桥（2026-12-26 用户定稿）
//
//   新标准：精英高端机器——整体性能（储电量/功率）为高级款 ×4，
//   拥有对应高级机的全部配方，且配方时间比高级款再短 40%（×0.6），
//   其余输入输出数据与高级款完全一致。
//
//   本脚本文件名用 zzzz_ 前缀保证比所有 zzz_ 脚本都晚加载（含 zzz_manganese_final.js）：
//   遍历本轮已添加的全部配方（event.addedRecipes），凡是以下高级配方类型的，
//   深拷贝一份改为对应精英类型：
//     · unbound:advanced_assembling                → unbound:elite_assembling
//     · new_horizoncore:advanced_lathe              → unbound:elite_lathe
//     · new_horizoncore:advanced_pressing           → unbound:elite_pressing
//     · new_horizoncore:advanced_fluid_solidifying  → unbound:elite_fluid_solidifying
//     · new_horizoncore:advanced_arc_furnacing      → unbound:elite_arc_furnacing
//     · new_horizoncore:advanced_laser_cutting      → unbound:elite_laser_cutting
//   统一转换：
//     · duration → round(duration × 0.6)（至少 1 tick）
//     · inputs.forge_energy[].content → ×4（320→1280；高精度 352→1408 等）
//     · id → <精英类型>/<后缀>（装配机沿用 advanced_assembling/ 之后的后缀；
//            其余三类把原 id 的 : 换成 _ 当后缀）
//   （高级配方不管是走桥、还是脚本里直接 event.custom，都已在 addedRecipes 里，
//    因此「所有高级机配方」自动全覆盖，无需逐脚本改。）
// ============================================================
ServerEvents.recipes(function (event) {
	if (Platform.mods['unbound'] == null) return

	// 高级配方类型 → 精英配方类型
	var MAP = {
		'unbound:advanced_assembling': 'unbound:elite_assembling',
		'new_horizoncore:advanced_lathe': 'unbound:elite_lathe',
		'new_horizoncore:advanced_pressing': 'unbound:elite_pressing',
		'new_horizoncore:advanced_fluid_solidifying': 'unbound:elite_fluid_solidifying',
		// 2026-12-26 追加：精英高端电弧炉 / 精英高端激光切割机
		'new_horizoncore:advanced_arc_furnacing': 'unbound:elite_arc_furnacing',
		'new_horizoncore:advanced_laser_cutting': 'unbound:elite_laser_cutting',
		// 2026-12-26 追加：精英高端化学机器五台
		'unbound:advanced_rotary': 'unbound:elite_rotary',
		'new_horizoncore:advanced_electrolyzer': 'unbound:elite_electrolyzing',
		'new_horizoncore:advanced_chemical_oxidizer': 'unbound:elite_oxidizing',
		'new_horizoncore:advanced_pressurized_chamber': 'unbound:elite_pressurizing',
		'new_horizoncore:advanced_filling': 'unbound:elite_filling'
	}

	var copied = 0
	var found = 0
	var failed = []
	var counts = {}
	try {
		var added = event.addedRecipes
		if (added == null) {
			console.error('[精英高端桥] event.addedRecipes 不可用，无法复制高级配方')
			return
		}
		// 先快照，避免边遍历边往同一集合里加配方
		var list = []
		var it = added.iterator()
		while (it.hasNext()) list.push(it.next())
		console.info('[精英高端桥] 本轮已添加配方 ' + list.length + ' 条，开始筛选高级配方')

		list.forEach(function (r) {
			try {
				var j = null
				if (r.json != null) {
					j = JSON.parse(r.json.toString())
				} else if (r.originalJson != null) {
					j = JSON.parse(r.originalJson.toString())
				}
				if (j == null || MAP[j.type] == null) return
				found++
				var target = MAP[j.type]

				var elite = JSON.parse(JSON.stringify(j))
				elite.type = target
				// 时间：比高级再短 40%
				if (typeof elite.duration === 'number') {
					elite.duration = Math.max(1, Math.round(elite.duration * 0.6))
				} else if (elite.duration != null) {
					var dn = Number(elite.duration)
					if (!isNaN(dn)) elite.duration = Math.max(1, Math.round(dn * 0.6))
				}
				// 功率 ×4：配方 forge_energy 内容 ×4
				if (elite.inputs && elite.inputs.forge_energy) {
					var es = elite.inputs.forge_energy
					for (var i = 0; i < es.length; i++) {
						var e = es[i]
						if (e == null) continue
						if (typeof e.content === 'number') {
							e.content = e.content * 4
						} else if (e.content != null && typeof e.content === 'object' && typeof e.content.value === 'number') {
							e.content.value = e.content.value * 4
						}
					}
				}
				// 新 id：<精英类型>/<后缀>
				var fullId = String(r.getId())
				var suffix = fullId
				if (j.type === 'unbound:advanced_assembling') {
					var marker = 'advanced_assembling/'
					var mi = fullId.indexOf(marker)
					if (mi >= 0) {
						suffix = fullId.substring(mi + marker.length)
					} else if (r.getPath) {
						var p = String(r.getPath())
						if (p.indexOf(marker) === 0) suffix = p.substring(marker.length)
					}
				} else {
					// 另外三类的原 id 命名空间五花八门（kubejs: / new_horizoncore: / unboundmm: / ...），
					// 路径里冒号不合法 → 统一小写并把非法字符换成 _（保留 / 用于分组）。
					suffix = fullId.toLowerCase().replace(/[^a-z0-9_\/.\-]/g, '_')
				}
				// 装配线兜底：有脚本用 `kubejs:soc_flow/soc_chip` 这类自定 id 直接加 advanced_assembling，
				// 其原 id 不含 advanced_assembling/ 标记，后缀里会残留冒号（12-26 报错源）→ 统一消毒
				suffix = suffix.toLowerCase().replace(/[^a-z0-9_\/.\-]/g, '_')
				event.custom(elite).id(target + '/' + suffix)
				copied++
				counts[target] = (counts[target] || 0) + 1
			} catch (e) {
				failed.push(String(e))
			}
		})
	} catch (e) {
		console.error('[精英高端桥] 异常：' + e)
	}
	var detail = []
	for (var k in counts) detail.push(k + '=' + counts[k])
	console.info('[精英高端桥] 高级→精英：发现 ' + found + ' 条，复制 ' + copied + ' 条（时长×0.6，forge_energy×4）' +
		(detail.length ? ' [' + detail.join(', ') + ']' : ''))
	if (failed.length) console.error('[精英高端桥] 失败 ' + failed.length + '：' + failed.join(' | '))
})
