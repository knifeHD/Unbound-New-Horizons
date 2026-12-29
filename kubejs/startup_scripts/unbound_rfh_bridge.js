// ============================================================
// 转底炉独立配方桥（startup 侧定义，2026-12-29）
//
//   ⚠ KubeJS 1.21.1 中 global 仅允许在 startup 脚本赋值；
//     server 脚本的 event.forEachRecipe 又看不到同一次 reload 内其它脚本
//     event.custom 出来的配方，因此必须在每条 HTR 配方的注册点就地调用
//     global.UB_RFH(event, htrRecipe, htrId)，就地生成转底炉镜像配方。
//
//   把 HTR 配方逐条复制为独立配方类型 new_horizoncore:rfh：
//     · forge_energy perTick ×3（每条能量输入）
//     · duration ×0.5（下限 1t）
//     · 其余 inputs / outputs / data（htr_tier、nh_circuit 等）原样保留
//     · 不叠加 HTR 超档曲线；JEI / 主控配方页直接显示转底炉实值
//
//   ID 映射：
//     new_horizoncore:htr/xxx → new_horizoncore:rfh/xxx
//     new_horizoncore:lines/x → new_horizoncore:rfh/lines_x
//     kubejs:htr_port/xxx     → new_horizoncore:rfh/htr_port_xxx
//     kubejs:soc_flow/xxx     → new_horizoncore:rfh/soc_flow_xxx
// ============================================================

global.UB_RFH = function (event, htrRecipe, htrId) {
	if (htrRecipe == null || htrRecipe.type !== 'new_horizoncore:htr') {
		console.error('[转底炉桥] 非法源配方（type 必须是 new_horizoncore:htr）: ' + htrId)
		return
	}

	// ① 原 HTR 配方（注册点原本的那条）
	event.custom(htrRecipe).id(htrId)

	// ② 转底炉独立配方：深拷贝 + 改类型 + FE/t ×3、duration ×0.5
	var rfh = JSON.parse(JSON.stringify(htrRecipe))
	rfh.type = 'new_horizoncore:rfh'
	delete rfh.recipe_pool
	rfh.duration = Math.max(1, Math.round((htrRecipe.duration || 1) * 0.5))

	var feList = rfh.inputs && rfh.inputs.forge_energy
	var feLog = '-'
	if (feList) {
		for (var i = 0; i < feList.length; i++) {
			var c = feList[i].content
			if (typeof c === 'number') {
				feList[i].content = Math.max(1, Math.round(c * 3))
				feLog = feList[i].content
			}
		}
	}

	var suffix = String(htrId).replace(/^[^:]+:/, '')
	if (suffix.indexOf('htr/') === 0) suffix = suffix.substring(4)
	var rfhId = 'new_horizoncore:rfh/' + suffix.replace(/[:\/]/g, '_')
	event.custom(rfh).id(rfhId)

	console.info('[转底炉桥] ' + htrId + ' → ' + rfhId + ' @ ' + rfh.duration + 't / ' + feLog + ' FE/t')
}

console.info('[转底炉桥] global.UB_RFH 已注册：独立配方类型 new_horizoncore:rfh，HTR 全部配方逐条 ×3 功率 / ×0.5 时间')
