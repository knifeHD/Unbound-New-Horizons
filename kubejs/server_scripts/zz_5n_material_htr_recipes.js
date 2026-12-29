// ============================================================
// 5N 复合合金 / 超强耐热盾板材 · HTR & 转底炉配方（server，/reload 生效）
//
//   两条配方经 global.UB_RFH 桥同时注册：
//     · HTR   new_horizoncore:htr，按本脚本原始时长与 FE/t 运行；
//     · 转底炉 new_horizoncore:rfh，独立落盘为 FE/t ×3、duration ×0.5（JEI 显示实值）。
//     转底炉线圈仅支持 MK4+（5N 超强集热线圈=4档 / MK5 深渊钽线圈=5档）。
//
//   线圈门槛：data.htr_tier = 3 → MK3 铌线圈起（HTR 需 ≥2 个能量输入口）；
//   转底炉线圈最低 4 档，因此天然满足 3 档门槛，且会按超档曲线进一步提速。
//
//   电路编号（data.nh_circuit，按 CircuitAssignments 规则每个配方类型独立 1..34）：
//     现有 HTR 50 条配方实占 #1–#9（#1 为 42 条自动染色，#2–#9 为 8 条固定）；
//     本批两条共用 5N 铂锭，必须互异，且全部避开 #1–#9：
//       #10 5N复合合金       （输入：5N铂锭 + 5N铱锭 + 超强耐热盾板材×2）
//       #11 超强耐热盾板材   （输入：高强纤维×2 + 生物纤维×6 + 5N铂锭×3）
//     两条均不与现有 #1–#9 配方构成「一份原料能开两条配方」的互抢。
//   脚本名 zz_ 确保晚于其它配方加载，先 remove(output) 清残留再注册，杜绝同产物双配方。
// ============================================================

ServerEvents.recipes(event => {
	const HTR = 'new_horizoncore:htr'
	const N = 'new_horizoncore:'
	const FE = fe => ({ content: fe, perTick: true })
	const IN = (item, count) => ({ content: { item: item, count: count || 1 } })
	const OUT = (item, count) => ({ content: { item: item, count: count || 1 } })

	function htrMat(id, circuit, durationTicks, fe, inputs, outputs) {
		var out = outputs[0].content.item
		event.remove({ output: out })
		global.UB_RFH(event, {
			type: HTR,
			priority: 0,
			duration: durationTicks,
			data: { nh_circuit: circuit, htr_tier: 3 },
			inputs: Object.assign({ item: inputs }, { forge_energy: [FE(fe)] }),
			outputs: { item: outputs }
		}, 'new_horizoncore:htr/' + id)
	}

	// ── #10 5N复合合金：1 5N铂锭 + 1 5N铱锭 + 2 超强耐热盾板材
	//    HTR 基础 200 秒 = 4000t / 1024 FE/t（MK3 铌线圈起，需 ≥2 能量口）
	//    转底炉（全部 MK4+ 线圈）：2000t（100 秒）/ 3072 FE/t
	htrMat('5n_composite_alloy', 10, 4000, 1024, [
		IN(N + 'platinum_ingot_5n', 1),
		IN(N + 'iridium_ingot_5n', 1),
		IN(N + 'ultra_heat_shield_plate', 2)
	], [OUT(N + '5n_composite_alloy', 1)])

	// ── #11 超强耐热盾板材：2 高强纤维 + 6 生物纤维 + 3 5N铂锭
	//    HTR 基础 120 秒 = 2400t / 1024 FE/t（MK3 铌线圈起，需 ≥2 能量口）
	//    转底炉（全部 MK4+ 线圈）：1200t（60 秒）/ 3072 FE/t
	htrMat('ultra_heat_shield_plate', 11, 2400, 1024, [
		IN(N + 'high_strength_fiber', 2),
		IN(N + 'bio_fiber', 6),
		IN(N + 'platinum_ingot_5n', 3)
	], [OUT(N + 'ultra_heat_shield_plate', 1)])

	console.info('[5N-HAP] 2 条 HTR/转底炉配方已注册（电路 #10/#11，htr_tier=3 铌线圈起）')
})
