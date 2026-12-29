// ============================================================
// LV 阶段「高级批量配方」—— 更简单/更少材料 → 更多产出
//                                          2026-12-18 用户定案
//
//   玩家反馈：LV 阶段部分材料产出效率偏低，希望加一条 LV 就能用的
//   「高级配方」—— 用更简单或更少的材料，一次产出更多。
//   用户定案（2026-12-18）：
//     · 高级配方 = 仍在 LV 阶段可用，不是跨阶段；
//     · 形式 = 新增并存，原配方保留作为入门；
//     · 产出档位 = 3 倍；
//     · IE 系（人造皮革 / 正负电极）的高级配方必须挂到【自建 MBD2 机器】，
//       不再是 IE 原版机器；
//     · AE 处理器（非 IE）一并纳入自建装配机。
//
//   三条配方一览（均新增、不 remove 任何原配方）：
//     ① 人造皮革  ：基础灌装机 basic_filling  100mB植物油 + 1麻布 → ×3
//                    （原 IE 装瓶机 125mB + 1麻布 + 板模具 → ×1；省流体、免模具）
//     ② 正/负电极 ：基础冲压机 basic_pressing  1铜/镍锭 + 电极模具 → ×6
//                    （原 IE 冲压机 1锭 + 电极模具 → ×2；3 倍）
//     ③ AE 处理器 ：基础装配机 unbound:assembling
//                    printed_silicon + 对应 printed 部件 + 红石 → ×3（一步到位）
//
//   串方排查：基础冲压机镜像池为板/齿轮/线/工具头（各用专用模具），
//     电极用专用 kubejs:electrode_mold；灌装机镜像表无麻布；
//     装配机无处理器配方。三条输入组合均独特，priority=-1 仅令高级配方优先匹配。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['new_horizoncore'] == null) return

	// ------------------------------------------------------------
	// ① 人造皮革 · 基础灌装机（自建 MBD2，替代 IE 装瓶机）
	//    更少流体（100 < 125mB）+ 免板模具 → 3 倍产出
	// ------------------------------------------------------------
	event.custom({
		type: 'new_horizoncore:basic_filling',
		priority: -1,
		duration: 100,
		inputs: {
			item: [{ content: { tag: 'c:fabric_hemp', count: 1 } }],
			fluid: [{ content: { tag: 'c:plantoil', amount: 100 } }],
			forge_energy: [{ content: 1, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: 'immersiveengineering:ersatz_leather', count: 3 } }]
		}
	}).id('unbound:lv_bulk/ersatz_leather')

	// ------------------------------------------------------------
	// ② 正/负电极 · 基础冲压机（自建 MBD2，替代 IE 冲压机）
	//    1 锭 + 专用电极模具(chance:0 不消耗) → 6 根（原 2 根的 3 倍）
	// ------------------------------------------------------------
	var ELECTRODES = [
		{ ingot: 'c:ingots/copper', out: 'kubejs:anode_cell' },
		{ ingot: 'c:ingots/nickel', out: 'kubejs:cathode_cell' }
	]
	ELECTRODES.forEach(function (e) {
		event.custom({
			type: 'new_horizoncore:basic_pressing',
			priority: -1,
			duration: 128,
			inputs: {
				item: [
					{ content: { tag: e.ingot, count: 1 } },
					{ content: { item: 'kubejs:electrode_mold', count: 1 }, chance: 0.0 }
				],
				forge_energy: [{ content: 40, perTick: true }]
			},
			outputs: {
				item: [{ content: { item: e.out, count: 6 } }]
			}
		}).id('unbound:lv_bulk/' + e.out.split(':')[1])
	})

	// ------------------------------------------------------------
	// ③ AE 处理器 · 基础装配机（自建 MBD2，替代 AE2 刻印机 3 步）
	//    printed_silicon + 对应 printed 部件 + 红石 → 3 个（一步到位）
	// ------------------------------------------------------------
	var PROCESSORS = [
		{ printed: 'ae2:printed_logic_processor', out: 'ae2:logic_processor' },
		{ printed: 'ae2:printed_calculation_processor', out: 'ae2:calculation_processor' },
		{ printed: 'ae2:printed_engineering_processor', out: 'ae2:engineering_processor' }
	]
	PROCESSORS.forEach(function (p) {
		event.custom({
			type: 'unbound:assembling',
			priority: -1,
			duration: 120,
			inputs: {
				item: [
					{ content: { item: 'ae2:printed_silicon', count: 1 } },
					{ content: { item: p.printed, count: 1 } },
					{ content: { item: 'minecraft:redstone', count: 1 } }
				],
				forge_energy: [{ content: 32, perTick: true }]
			},
			outputs: {
				item: [{ content: { item: p.out, count: 3 } }]
			}
		}).id('unbound:lv_bulk/' + p.out.split(':')[1])
	})

	console.info('[LV高级批量] 已注册：人造皮革×3(灌装机) / 阴阳电极×6(冲压机) / AE处理器×3(装配机) —— 共 6 条，新增并存，3 倍产出')
})
