// ============================================================
// 全作物双园艺机培育配方（server，/reload 热更新）2026-12-18 用户定稿
//
//   需求：检索包内种子/作物（无种子用作物本体），为所有作物同时添加
//         IE 园艺机(immersiveengineering:cloche) + LTX 园艺机(ltxi:garden_simulating) 培育配方；
//         LTX 园艺机平均消耗(水量)与时间 = IE 的 0.5 倍。
//
//   ★ 参数规则（全表统一）：
//     · IE 时间 T：沿用 IE 钟罩原版工时（原版无的按同类对齐）；
//     · LTX craft_time = round(T/2)；
//     · LTX 水量 = LTX 原版同作物基准水量 × 0.5（用户 2026-12-18 定案）：
//       基准取 LTX jar 内 garden_simulating 该作物原水量，FD/UBe/自制按同类对齐，最小 10mB。
//     · 输入：有种子用种子，无种子用作物本体；consume_chance:0 种苗不消耗（对齐两机原版）。
//     · 范围：农作物+花+蘑菇+自制；树苗→原木/树叶 lumber/foliage 原生配方不动。
//
//   ⚠ 先按【产出】移除两机旧培育配方（按 input 会误删 crimson_fungus→stem 等树木链），再用统一 id 重建。
//   ⚠ 电浆果杂交链（moondew_seed+生物质→spark_fruit_seed 20%）与 moondew 旧 id 不动；
//     本脚本只重建通用培育配方。
// ============================================================

ServerEvents.recipes(event => {
	var IE = 'immersiveengineering:cloche'
	var LT = 'ltxi:garden_simulating'

	// [key,输入,产出id,数量,IE时间T,soil,render,mode,备注,额外产物,LTX基准水量mB]
	var CROPS = [
		["wheat", "minecraft:wheat_seeds", "minecraft:wheat", 2, 640, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "minecraft:wheat"}, "ltxi:farming", "小麦种子→麦", [{"chance": 0.25, "output": {"id": "minecraft:wheat_seeds"}}], 250],
		["carrot", "minecraft:carrot", "minecraft:carrot", 2, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "minecraft:carrots"}, "ltxi:farming", "胡萝卜本体即种子", [], 250],
		["potato", "minecraft:potato", "minecraft:potato", 2, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "minecraft:potatoes"}, "ltxi:farming", "马铃薯本体即种子", [], 250],
		["beetroot", "minecraft:beetroot_seeds", "minecraft:beetroot", 2, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "minecraft:beetroots"}, "ltxi:farming", "甜菜种子→根", [{"chance": 0.25, "output": {"id": "minecraft:beetroot_seeds"}}], 250],
		["melon", "minecraft:melon_seeds", "minecraft:melon", 1, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:stem", "crop": "minecraft:melon", "attachedStem": "minecraft:attached_melon_stem", "stem": "minecraft:melon_stem"}, "ltxi:farming", "西瓜藤蔓", [], 1000],
		["pumpkin", "minecraft:pumpkin_seeds", "minecraft:pumpkin", 1, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:stem", "crop": "minecraft:pumpkin", "attachedStem": "minecraft:attached_pumpkin_stem", "stem": "minecraft:pumpkin_stem"}, "ltxi:farming", "南瓜藤蔓", [], 1000],
		["nether_wart", "minecraft:nether_wart", "minecraft:nether_wart", 2, 800, {"item": "minecraft:soul_sand"}, {"type": "immersiveengineering:crop", "block": "minecraft:nether_wart"}, "ltxi:farming", "地狱疣", [], 250],
		["torchflower", "minecraft:torchflower_seeds", "minecraft:torchflower", 1, 1200, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "minecraft:torchflower_crop"}, "ltxi:farming", "火把花", [], 500],
		["pitcher", "minecraft:pitcher_pod", "minecraft:pitcher_plant", 1, 1200, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:doublecrop", "block": "minecraft:pitcher_crop", "doublingAge": 3}, "ltxi:farming", "猪笼草", [], 500],
		["sweet_berries", "minecraft:sweet_berries", "minecraft:sweet_berries", 2, 560, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "minecraft:sweet_berry_bush"}, "ltxi:farming", "甜浆果", [], 250],
		["glow_berries", "minecraft:glow_berries", "minecraft:glow_berries", 1, 640, {"item": "minecraft:moss_block"}, {"type": "immersiveengineering:crop", "block": "minecraft:cave_vines"}, "ltxi:farming", "发光浆果", [], 250],
		["chorus_fruit", "minecraft:chorus_flower", "minecraft:chorus_fruit", 2, 480, {"item": "minecraft:end_stone"}, {"type": "immersiveengineering:chorus"}, "ltxi:farming", "紫颂果", [], 1000],
		["cocoa_beans", "minecraft:cocoa_beans", "minecraft:cocoa_beans", 2, 600, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:cocoa"}, "ltxi:farming", "可可豆", [], 500],
		["bamboo", "minecraft:bamboo", "minecraft:bamboo", 1, 560, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:stacking", "block": "minecraft:bamboo"}, "ltxi:farming", "竹子", [], 500],
		["sugar_cane", "minecraft:sugar_cane", "minecraft:sugar_cane", 1, 560, {"tag": "c:sands"}, {"type": "immersiveengineering:stacking", "block": "minecraft:sugar_cane"}, "ltxi:farming", "甘蔗", [], 500],
		["cactus", "minecraft:cactus", "minecraft:cactus", 1, 560, {"tag": "c:sands"}, {"type": "immersiveengineering:stacking", "block": "minecraft:cactus"}, "ltxi:farming", "仙人掌", [], 125],
		["kelp", "minecraft:kelp", "minecraft:kelp", 1, 600, {"tag": "c:sands"}, {"type": "immersiveengineering:generic", "block": "minecraft:kelp"}, "ltxi:farming", "海带", [], 1000],
		["sea_pickle", "minecraft:sea_pickle", "minecraft:sea_pickle", 2, 600, {"tag": "c:sands"}, {"type": "immersiveengineering:generic", "block": "minecraft:sea_pickle"}, "ltxi:farming", "海胆", [], 1000],
		["hemp", "immersiveengineering:seed", "immersiveengineering:hemp_fiber", 1, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:doublecrop", "block": "immersiveengineering:hemp", "doublingAge": 3}, "ltxi:farming", "IE大麻", [{"chance": 0.5, "output": {"id": "immersiveengineering:seed"}}], 250],
		["brown_mushroom", "minecraft:brown_mushroom", "minecraft:brown_mushroom", 1, 480, [{"item": "minecraft:mycelium"}, {"item": "minecraft:podzol"}], {"type": "immersiveengineering:generic", "block": "minecraft:brown_mushroom"}, "ltxi:farming", "棕蘑菇", [], 250],
		["red_mushroom", "minecraft:red_mushroom", "minecraft:red_mushroom", 1, 480, [{"item": "minecraft:mycelium"}, {"item": "minecraft:podzol"}], {"type": "immersiveengineering:generic", "block": "minecraft:red_mushroom"}, "ltxi:farming", "红蘑菇", [], 250],
		["crimson_fungus", "minecraft:crimson_fungus", "minecraft:crimson_fungus", 1, 560, {"item": "minecraft:crimson_nylium"}, {"type": "immersiveengineering:generic", "block": "minecraft:crimson_fungus"}, "ltxi:farming", "绯红菌", [], 250],
		["warped_fungus", "minecraft:warped_fungus", "minecraft:warped_fungus", 1, 560, {"item": "minecraft:warped_nylium"}, {"type": "immersiveengineering:generic", "block": "minecraft:warped_fungus"}, "ltxi:farming", "诡异菌", [], 250],
		["allium", "minecraft:allium", "minecraft:allium", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:allium"}, null, "花", [], 125],
		["azure_bluet", "minecraft:azure_bluet", "minecraft:azure_bluet", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:azure_bluet"}, null, "花", [], 125],
		["blue_orchid", "minecraft:blue_orchid", "minecraft:blue_orchid", 1, 480, {"item": "minecraft:mud"}, {"type": "immersiveengineering:generic", "block": "minecraft:blue_orchid"}, null, "花", [], 125],
		["cornflower", "minecraft:cornflower", "minecraft:cornflower", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:cornflower"}, null, "花", [], 125],
		["dandelion", "minecraft:dandelion", "minecraft:dandelion", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:dandelion"}, null, "花", [], 125],
		["lily_of_the_valley", "minecraft:lily_of_the_valley", "minecraft:lily_of_the_valley", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:lily_of_the_valley"}, null, "花", [], 125],
		["orange_tulip", "minecraft:orange_tulip", "minecraft:orange_tulip", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:orange_tulip"}, null, "花", [], 125],
		["oxeye_daisy", "minecraft:oxeye_daisy", "minecraft:oxeye_daisy", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:oxeye_daisy"}, null, "花", [], 125],
		["pink_tulip", "minecraft:pink_tulip", "minecraft:pink_tulip", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:pink_tulip"}, null, "花", [], 125],
		["poppy", "minecraft:poppy", "minecraft:poppy", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:poppy"}, null, "花", [], 125],
		["red_tulip", "minecraft:red_tulip", "minecraft:red_tulip", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:red_tulip"}, null, "花", [], 125],
		["white_tulip", "minecraft:white_tulip", "minecraft:white_tulip", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:white_tulip"}, null, "花", [], 125],
		["wither_rose", "minecraft:wither_rose", "minecraft:wither_rose", 1, 480, {"item": "minecraft:soul_soil"}, {"type": "immersiveengineering:generic", "block": "minecraft:wither_rose"}, null, "花", [], 500],
		["lilac", "minecraft:lilac", "minecraft:lilac", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:doubleflower", "block": "minecraft:lilac"}, null, "高花", [], 250],
		["peony", "minecraft:peony", "minecraft:peony", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:doubleflower", "block": "minecraft:peony"}, null, "高花", [], 250],
		["rose_bush", "minecraft:rose_bush", "minecraft:rose_bush", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:doubleflower", "block": "minecraft:rose_bush"}, null, "高花", [], 250],
		["sunflower", "minecraft:sunflower", "minecraft:sunflower", 1, 480, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:doubleflower", "block": "minecraft:sunflower"}, null, "高花", [], 250],
		["fern", "minecraft:fern", "minecraft:fern", 1, 480, {"item": "minecraft:coarse_dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:fern"}, null, "蕨", [], 250],
		["short_grass", "minecraft:short_grass", "minecraft:short_grass", 1, 480, {"item": "minecraft:coarse_dirt"}, {"type": "immersiveengineering:generic", "block": "minecraft:short_grass"}, null, "草", [], 250],
		["moss", "minecraft:moss_block", "minecraft:moss_block", 1, 1200, {"tag": "c:cobblestones"}, {"type": "immersiveengineering:generic", "block": "minecraft:moss_carpet"}, null, "苔藓", [], 500],
		["fd_rice", "farmersdelight:rice_panicle", "farmersdelight:rice", 2, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "farmersdelight:rice"}, "ltxi:farming", "水稻", [], 1000],
		["fd_tomato", "farmersdelight:tomato_seeds", "farmersdelight:tomato", 3, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "farmersdelight:tomatoes"}, "ltxi:farming", "番茄", [], 250],
		["fd_onion", "farmersdelight:onion", "farmersdelight:onion", 2, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "farmersdelight:onions"}, "ltxi:farming", "洋葱", [], 250],
		["fd_cabbage", "farmersdelight:cabbage_seeds", "farmersdelight:cabbage", 2, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "farmersdelight:cabbages"}, "ltxi:farming", "卷心菜", [], 250],
		["ube_garlic", "ubesdelight:garlic", "ubesdelight:garlic", 2, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "ubesdelight:garlic_crop"}, "ltxi:farming", "大蒜", [], 250],
		["ube_ginger", "ubesdelight:ginger", "ubesdelight:ginger", 2, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "ubesdelight:ginger_crop"}, "ltxi:farming", "生姜", [], 250],
		["ube_lemongrass", "ubesdelight:lemongrass_seeds", "ubesdelight:lemongrass", 2, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "ubesdelight:lemongrass_leaf_crop"}, "ltxi:farming", "香茅", [], 250],
		["ube_ube", "ubesdelight:ube", "ubesdelight:ube", 2, 800, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:crop", "block": "ubesdelight:ube_crop"}, "ltxi:farming", "紫薯", [], 250],
		["moondew", "kubejs:moondew_seed", "kubejs:moondew_seg0", 10, 1200, {"item": "kubejs:water_ice"}, {"type": "immersiveengineering:generic", "block": "kubejs:moondew_seg0"}, "ltxi:farming", "月露果", [], 250],
		["spark_fruit", "ltxi:spark_fruit", "ltxi:spark_fruit", 1, 600, {"item": "minecraft:dirt"}, {"type": "immersiveengineering:generic", "block": "ltxi:spark_fruit"}, "ltxi:orchard", "电浆果自繁", [], 500],
	]

	// 先按【产出】移除旧培育配方（IE 钟罩 + LTX 数字花园），再用统一 id 重建。
	// ⚠ 不按 input 移除：crimson_fungus / warped_fungus 等同时是 lumber/foliage 树木链的输入，
	//   按 input 会误删 oak_log / nether_wart_block 等树木配方；按 output 只命中作物本体，安全。
	CROPS.forEach(function (c) {
		// 电浆果：保留用户设计的生物质培育链（spark_fruit_seed+生物质→果），
		// 其产出同为 ltxi:spark_fruit，按 output 移除会误删——跳过，两条输入不同不冲突。
		if (c[0] === 'spark_fruit') return
		var out = c[2]
		try { event.remove({ type: IE, output: out }) } catch (e) { }
		try { event.remove({ type: LT, output: out }) } catch (e) { }
	})

	var okIE = 0, okLT = 0
	CROPS.forEach(function (c) {
		var key=c[0], input=c[1], out=c[2], cnt=c[3], T=c[4]
		var soil=c[5], render=c[6], mode=c[7], extra=c[9]||[], ltw=c[10]
		var ltTime = Math.max(20, Math.round(T / 2))
		var ltWater = Math.max(10, Math.round(ltw / 2))

		var results = [{ id: out, count: cnt }]
		for (var i=0;i<extra.length;i++){ results.push(extra[i]) }
		var ieInput = input.charAt(0)==='#' ? { tag: input.substring(1) } : { item: input }
		event.custom({ type: IE, input: ieInput, render: render, soil: soil, results: results, time: T })
			.id('kubejs:cloche/' + key)
		okIE++

		var ingredient = input.charAt(0)==='#'
			? { tag: input.substring(1), count: 1, consume_chance: 0.0 }
			: { item: input, count: 1, consume_chance: 0.0 }
		var ltRes = [{ id: out, count: cnt }]
		for (var j=0;j<extra.length;j++){ var e=extra[j]
			if (e.output) ltRes.push({ id: e.output.id, count: 1, chance: e.chance }) }
		var garden = { type: LT, craft_time: ltTime, ingredients: [ingredient],
			fluid_ingredients: [{ fluid: 'minecraft:water', amount: ltWater }],
			item_results: ltRes }
		if (mode) garden.mode = mode
		event.custom(garden).id('kubejs:garden_simulating/crop_' + key)
		okLT++
	})

	console.info('[全作物园艺] IE钟罩 '+okIE+' 条 + LTX数字花园 '+okLT+' 条（LTX 时间=IE×0.5，水量=LTX原版基准×0.5）')
})
