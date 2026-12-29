// ============================================================
// 砷化镓高温提取（server，/reload 热更新）2026-12-18 定稿 v2
//
//   需求原话：「20铝土矿粉+催化剂（LV阶段材料可合成），在HTR内得到砷化镓粉」
//
//   ★ 2026-12-18 修正 v3（v2 概率区间已作废）：
//     · 原料 = 20 个铝土矿粉 = c:dusts/aluminum（内容即 immersiveengineering:dust_aluminum）。
//     · 产出改为【固定 8 个】砷化镓粉，取消概率区间。
//     · 催化剂 kubejs:gaas_catalyst = 石英+金锭+红石（LV 阶段基础材料，工作台可合成）。
//       ★ 2026-12-18 修正 v4：原用「黏土球+铜锭+石英」与轻馏分精馏催化剂(benzene_catalyst)
//         配方图案+材料完全相同，两个催化剂重复。现改为「石英+金锭+红石」十字图案，
//         与轻馏分(黏土+铜+石英)、重馏分(黏土+银板+铁)均不重复，且全部 LV 可及。
//
//   ⚠ 关键：HTR 配方类型 UI 只有 2 个物品输出槽（HtrMachine.java 的 Spec(4, 2, 1, ...)）。
//     旧 v2 写了 10 条概率输出，超出槽位被截断，玩家实际只拿到 2 个 —— 这就是「产出 2 个」的根因。
//     因此固定 8 个必须合并成 1 条 count:8 输出，而不是 8 条 count:1。
//   ⚠ 催化剂 chance:0.0 —— 放入不消耗（与苯/甲苯催化剂一致）。
//   ⚠ 档位 1（MK1 线圈即可），因为这是 LV 阶段材料（二极管用）。
// ============================================================
ServerEvents.recipes(event => {
	var HTR = 'new_horizoncore:htr'
	var GAAS = 'kubejs:gallium_arsenide_dust'
	var CAT = 'kubejs:gaas_catalyst'
	var TAGIN = (tag, count) => ({ content: { tag: tag, count: count || 1 } })

	// ---------- ① 催化剂获取（LV 工作台，石英+金锭+红石，无循环依赖） ----------
	// 十字图案、材料均与轻馏分/重馏分催化剂不同，避免三者配方重复
	event.remove({ output: CAT })
	event.shaped('2x ' + CAT, [
		' A ',
		'BCB',
		' A '
	], {
		A: 'minecraft:quartz',
		B: 'minecraft:gold_ingot',
		C: 'minecraft:redstone'
	}).id('kubejs:catalyst/gaas')

	// ---------- ② HTR 高温提取：20 铝土矿粉 + 催化剂 → 固定产出 8 砷化镓粉 ----------
	// 单条 count:8 输出，避开 HTR 仅 2 个输出槽的限制（多条输出会被截断）
	var outs = [{ content: { item: GAAS, count: 8 } }]

	global.UB_RFH(event, {
		type: HTR,
		priority: 0,
		duration: 800,
		data: { htr_tier: 1 },
		inputs: {
			item: [
				TAGIN('c:dusts/aluminum', 20),                          // 20 铝土矿粉（铝粉）
				{ content: { item: CAT, count: 1 }, chance: 0.0 }        // 催化剂：放入不消耗
			],
			forge_energy: [{ content: 512, perTick: true }]
		},
		outputs: { item: outs }
	}, 'new_horizoncore:htr/gaas_extraction')

	console.info('[GaAs] 催化剂=石英+金锭+红石(十字,区别于轻馏分黏土+铜+石英)；HTR：20 铝土矿粉+催化剂(不消耗)→砷化镓粉×8（800t/512FE·MK1）')
})
