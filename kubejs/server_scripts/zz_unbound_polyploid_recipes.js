// ============================================================
// 多倍体果实 · 诱导与扩繁配方（2026-12-28 用户定稿）
//
//   ① 生物培养罐 new_horizoncore:bio_reactor（1024 FE/t，400t）：
//        基因片段×1 + 对应菌种管×1 + 本体果实×1
//        → 对应多倍体果实×1（45% / 56% / 63%）
//        失败赔偿 2~3 mB MEK 生物质 mekanism:bio：
//          · 2 mB，chance = 1 - p
//          · +1 mB，chance = (1 - p) / 2
//        ⚠ MBD2 的每个输出按 chance 独立掷骰（MBDRecipe.handleRecipe），
//          无法用纯配方 JSON 做「与果实互斥」的赔偿；故失败时得 2 或 3 mB
//          （各约 50%），成功时另有 (1-p)/2 概率附带 1 mB 生物质。
//        电路 #14 / #15 / #16：培养罐 1–34 号均已被既有配方占用，
//          这三条与 #14–#16 原配方（纯化/保种）的输入完全不相交，不会互抢。
//
//   ② 生物培养温室 new_horizoncore:bio_greenhouse（1024 FE/t，320t）：
//        对应多倍体果实×1（母本）+ 水 1B（1000 mB）→ 本体果实×4 + 对应多倍体果实×1
//        电路 #20 / #21 / #22（温室自有固定号 1–13，自动染色配方遇冲突会被避让）。
//
//   ⚠ 产物 id 核对：月露果本体 = kubejs:moondew_seg0，强酸梅 = ltxi:vitriol_berries，
//     电浆果 = ltxi:spark_fruit；MEK 生物质走 outputs.mek_chemical，不是 item/fluid。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var REACTOR = 'new_horizoncore:bio_reactor'
	var GREENHOUSE = 'new_horizoncore:bio_greenhouse'
	var FE = 1024
	var GENE = 'new_horizoncore:gene_fragment'
	var BIO = 'mekanism:bio'
	var WATER = 'minecraft:water'

	var ch = function (x, p) { x.chance = p; return x }
	var I = function (id, count) { return { content: { item: id, count: count || 1 } } }
	var F = function (fluid, amount) { return { content: { fluid: fluid, amount: amount } } }
	var C = function (chem, amount) { return { content: { chemical: chem, amount: amount } } }

	// [后缀, 本体果实, 菌种管, 多倍体产物, 诱导成功率, 培养罐电路, 温室电路]
	var LINE = [
		['polyploid_moondew', 'kubejs:moondew_seg0', 'new_horizoncore:culture_vial_fiber',
			'kubejs:polyploid_moondew_fruit', 0.45, 14, 20],
		['polyploid_vitriol', 'ltxi:vitriol_berries', 'new_horizoncore:culture_vial_methanogen',
			'kubejs:polyploid_vitriol_berries', 0.56, 15, 21],
		['polyploid_spark', 'ltxi:spark_fruit', 'new_horizoncore:culture_vial_enzyme',
			'kubejs:polyploid_spark_fruit', 0.63, 16, 22]
	]

	var done = 0
	var failed = []
	LINE.forEach(function (row) {
		var rid = row[0], base = row[1], vial = row[2], poly = row[3]
		var p = row[4], cReactor = row[5], cGreenhouse = row[6]
		var fail = 1 - p
		try {
			// ① 培养罐：基因诱导（概率产出 + 失败赔偿 MEK 生物质 2~3 mB）
			event.custom({
				type: REACTOR,
				priority: 0,
				duration: 400,
				inputs: {
					forge_energy: [{ content: FE, perTick: true }],
					item: [I(GENE, 1), I(vial, 1), I(base, 1)]
				},
				outputs: {
					item: [ch(I(poly, 1), p)],
					mek_chemical: [ch(C(BIO, 2), fail), ch(C(BIO, 1), fail * 0.5)]
				},
				data: { nh_circuit: cReactor }
			}).id('new_horizoncore:lines/' + rid + '_induce')

			// ② 温室：多倍体母本×1 + 1B 水扩繁，4 本体 + 1 多倍体（母本返还）
			event.custom({
				type: GREENHOUSE,
				priority: 0,
				duration: 320,
				inputs: {
					forge_energy: [{ content: FE, perTick: true }],
					item: [I(poly, 1)],
					fluid: [F(WATER, 1000)]
				},
				outputs: {
					item: [I(base, 4), I(poly, 1)]
				},
				data: { nh_circuit: cGreenhouse }
			}).id('new_horizoncore:lines/' + rid + '_cultivate')

			done += 2
		} catch (e) {
			failed.push(rid + ' :: ' + e)
		}
	})

	console.info('[多倍体果实] 诱导 3 条（培养罐 #14/#15/#16：45%/56%/63%，失败赔 2~3mB mekanism:bio）' +
		' + 扩繁 3 条（温室 #20/#21/#22：多倍体母本×1 + 水 1000mB / 320t → 本体×4 + 多倍体×1），共 ' + done + '/6 条')
	if (failed.length > 0) console.error('[多倍体果实] 失败：' + failed.join(' | '))
})
