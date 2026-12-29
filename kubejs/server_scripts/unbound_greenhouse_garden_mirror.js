// ============================================================
// 生物培养温室（bio_greenhouse）· 镜像 LTX 园艺机（ltxi:digital_garden / garden_simulating）全部配方
// 2026-12-28 用户要求：温室拥有 LTX 园艺机的所有配方；功率同其他温室配方（1024 FE/t），时间缩短 30%（×0.7）。
// 由 LTX 0.30.1 jar 的 data/ltxi/recipe/garden_simulating/*.json 自动生成（默认工时 600t，显式 craft_time 优先）。
// 电路号不写死：交给 CircuitAssignments 自动染色（与温室自有配方 1–12 固定号共存，冲突会被自动避让）。
// ============================================================

ServerEvents.recipes(event => {
	var TYPE = 'new_horizoncore:bio_greenhouse'
	var FE = 1024
	var ok = 0, failed = []
	var RECIPES = [
		{"name": "acacia_leaves", "dur": 210, "in": [{"count": 1, "item": "minecraft:acacia_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:acacia_leaves", "count": 8}]},
		{"name": "acacia_log", "dur": 420, "in": [{"count": 1, "item": "minecraft:acacia_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:acacia_log", "count": 4}]},
		{"name": "acacia_sapling", "dur": 210, "in": [{"count": 1, "item": "minecraft:acacia_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:acacia_sapling", "count": 1}]},
		{"name": "allium", "dur": 210, "in": [{"count": 1, "item": "minecraft:allium", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:allium", "count": 1}]},
		{"name": "apple", "dur": 420, "in": [{"count": 1, "tag": "ltxi:apple_saplings", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:apple", "count": 3}]},
		{"name": "azalea", "dur": 210, "in": [{"count": 1, "item": "minecraft:azalea", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:azalea", "count": 1}]},
		{"name": "azalea_leaves", "dur": 210, "in": [{"count": 1, "item": "minecraft:azalea", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:azalea_leaves", "count": 8}]},
		{"name": "azure_bluet", "dur": 210, "in": [{"count": 1, "item": "minecraft:azure_bluet", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:azure_bluet", "count": 1}]},
		{"name": "bamboo", "dur": 420, "in": [{"count": 1, "item": "minecraft:bamboo", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 500}], "out": [{"item": "minecraft:bamboo", "count": 1}]},
		{"name": "beetroot", "dur": 420, "in": [{"count": 1, "item": "minecraft:beetroot_seeds", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:beetroot", "count": 2}]},
		{"name": "birch_leaves", "dur": 210, "in": [{"count": 1, "item": "minecraft:birch_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:birch_leaves", "count": 8}]},
		{"name": "birch_log", "dur": 420, "in": [{"count": 1, "item": "minecraft:birch_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:birch_log", "count": 4}]},
		{"name": "birch_sapling", "dur": 210, "in": [{"count": 1, "item": "minecraft:birch_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:birch_sapling", "count": 1}]},
		{"name": "blue_orchid", "dur": 210, "in": [{"count": 1, "item": "minecraft:blue_orchid", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:blue_orchid", "count": 1}]},
		{"name": "brown_mushroom", "dur": 420, "in": [{"count": 1, "item": "minecraft:brown_mushroom", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:brown_mushroom", "count": 1}]},
		{"name": "cactus", "dur": 420, "in": [{"count": 1, "item": "minecraft:cactus", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:cactus", "count": 1}]},
		{"name": "carrot", "dur": 420, "in": [{"count": 1, "item": "minecraft:carrot", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:carrot", "count": 2}]},
		{"name": "cherry_leaves", "dur": 210, "in": [{"count": 1, "item": "minecraft:cherry_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:cherry_leaves", "count": 8}]},
		{"name": "cherry_log", "dur": 420, "in": [{"count": 1, "item": "minecraft:cherry_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:cherry_log", "count": 4}]},
		{"name": "cherry_sapling", "dur": 210, "in": [{"count": 1, "item": "minecraft:cherry_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:cherry_sapling", "count": 1}]},
		{"name": "chorus_fruit", "dur": 420, "in": [{"count": 1, "item": "minecraft:chorus_flower", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:chorus_fruit", "count": 2}]},
		{"name": "cocoa_beans", "dur": 420, "in": [{"count": 1, "item": "minecraft:cocoa_beans", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 500}], "out": [{"item": "minecraft:cocoa_beans", "count": 2}]},
		{"name": "cornflower", "dur": 210, "in": [{"count": 1, "item": "minecraft:cornflower", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:cornflower", "count": 1}]},
		{"name": "crimson_fungus", "dur": 210, "in": [{"count": 1, "item": "minecraft:crimson_fungus", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:crimson_fungus", "count": 1}]},
		{"name": "crimson_stem", "dur": 420, "in": [{"count": 1, "item": "minecraft:crimson_fungus", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:crimson_stem", "count": 4}]},
		{"name": "dandelion", "dur": 210, "in": [{"count": 1, "item": "minecraft:dandelion", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:dandelion", "count": 1}]},
		{"name": "dark_oak_leaves", "dur": 210, "in": [{"count": 1, "item": "minecraft:dark_oak_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:dark_oak_leaves", "count": 8}]},
		{"name": "dark_oak_log", "dur": 420, "in": [{"count": 1, "item": "minecraft:dark_oak_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:dark_oak_log", "count": 4}]},
		{"name": "dark_oak_sapling", "dur": 210, "in": [{"count": 1, "item": "minecraft:dark_oak_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:dark_oak_sapling", "count": 1}]},
		{"name": "flowering_azalea", "dur": 210, "in": [{"count": 1, "item": "minecraft:flowering_azalea", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:flowering_azalea", "count": 1}]},
		{"name": "flowering_azalea_leaves", "dur": 210, "in": [{"count": 1, "item": "minecraft:flowering_azalea", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:flowering_azalea_leaves", "count": 8}]},
		{"name": "gloom_shroom", "dur": 840, "in": [{"count": 1, "item": "ltxi:gloom_shroom", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 10000}], "out": [{"item": "ltxi:gloom_shroom", "count": 1}]},
		{"name": "glow_berries", "dur": 420, "in": [{"count": 1, "item": "minecraft:glow_berries", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:glow_berries", "count": 1}]},
		{"name": "jungle_leaves", "dur": 210, "in": [{"count": 1, "item": "minecraft:jungle_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:jungle_leaves", "count": 8}]},
		{"name": "jungle_log", "dur": 420, "in": [{"count": 1, "item": "minecraft:jungle_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:jungle_log", "count": 4}]},
		{"name": "jungle_sapling", "dur": 210, "in": [{"count": 1, "item": "minecraft:jungle_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:jungle_sapling", "count": 1}]},
		{"name": "kelp", "dur": 420, "in": [{"count": 1, "item": "minecraft:kelp", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:kelp", "count": 1}]},
		{"name": "lilac", "dur": 210, "in": [{"count": 1, "item": "minecraft:lilac", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:lilac", "count": 1}]},
		{"name": "lily_of_the_valley", "dur": 210, "in": [{"count": 1, "item": "minecraft:lily_of_the_valley", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:lily_of_the_valley", "count": 1}]},
		{"name": "mangrove_leaves", "dur": 210, "in": [{"count": 1, "item": "minecraft:mangrove_propagule", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:mangrove_leaves", "count": 8}]},
		{"name": "mangrove_log", "dur": 420, "in": [{"count": 1, "item": "minecraft:mangrove_propagule", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:mangrove_log", "count": 4}]},
		{"name": "mangrove_propagule", "dur": 210, "in": [{"count": 1, "item": "minecraft:mangrove_propagule", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:mangrove_propagule", "count": 1}]},
		{"name": "melon", "dur": 420, "in": [{"count": 1, "item": "minecraft:melon_seeds", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:melon", "count": 1}]},
		{"name": "nether_wart", "dur": 420, "in": [{"count": 1, "item": "minecraft:nether_wart", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:nether_wart", "count": 1}]},
		{"name": "nether_wart_block", "dur": 210, "in": [{"count": 1, "item": "minecraft:crimson_fungus", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:nether_wart_block", "count": 2}]},
		{"name": "oak_leaves", "dur": 210, "in": [{"count": 1, "item": "minecraft:oak_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:oak_leaves", "count": 8}]},
		{"name": "oak_log", "dur": 420, "in": [{"count": 1, "item": "minecraft:oak_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:oak_log", "count": 4}]},
		{"name": "oak_sapling", "dur": 210, "in": [{"count": 1, "item": "minecraft:oak_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:oak_sapling", "count": 1}]},
		{"name": "orange_tulip", "dur": 210, "in": [{"count": 1, "item": "minecraft:orange_tulip", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:orange_tulip", "count": 1}]},
		{"name": "oxeye_daisy", "dur": 210, "in": [{"count": 1, "item": "minecraft:oxeye_daisy", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:oxeye_daisy", "count": 1}]},
		{"name": "peony", "dur": 210, "in": [{"count": 1, "item": "minecraft:peony", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:peony", "count": 1}]},
		{"name": "pink_tulip", "dur": 210, "in": [{"count": 1, "item": "minecraft:pink_tulip", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:pink_tulip", "count": 1}]},
		{"name": "pitcher_plant", "dur": 420, "in": [{"count": 1, "item": "minecraft:pitcher_pod", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 500}], "out": [{"item": "minecraft:pitcher_plant", "count": 1}]},
		{"name": "poppy", "dur": 210, "in": [{"count": 1, "item": "minecraft:poppy", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:poppy", "count": 1}]},
		{"name": "potato", "dur": 420, "in": [{"count": 1, "item": "minecraft:potato", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:potato", "count": 2}]},
		{"name": "pumpkin", "dur": 420, "in": [{"count": 1, "item": "minecraft:pumpkin_seeds", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:pumpkin", "count": 1}]},
		{"name": "red_mushroom", "dur": 420, "in": [{"count": 1, "item": "minecraft:red_mushroom", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:red_mushroom", "count": 1}]},
		{"name": "red_tulip", "dur": 210, "in": [{"count": 1, "item": "minecraft:red_tulip", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:red_tulip", "count": 1}]},
		{"name": "rose_bush", "dur": 210, "in": [{"count": 1, "item": "minecraft:rose_bush", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:rose_bush", "count": 1}]},
		{"name": "sea_pickle", "dur": 420, "in": [{"count": 1, "item": "minecraft:sea_pickle", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:sea_pickle", "count": 2}]},
		{"name": "spark_fruit", "dur": 420, "in": [{"count": 1, "item": "ltxi:spark_fruit", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 500}], "out": [{"item": "ltxi:spark_fruit", "count": 1}]},
		{"name": "spruce_leaves", "dur": 210, "in": [{"count": 1, "item": "minecraft:spruce_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:spruce_leaves", "count": 8}]},
		{"name": "spruce_log", "dur": 420, "in": [{"count": 1, "item": "minecraft:spruce_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:spruce_log", "count": 4}]},
		{"name": "spruce_sapling", "dur": 210, "in": [{"count": 1, "item": "minecraft:spruce_sapling", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:spruce_sapling", "count": 1}]},
		{"name": "sugar_cane", "dur": 420, "in": [{"count": 1, "item": "minecraft:sugar_cane", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 500}], "out": [{"item": "minecraft:sugar_cane", "count": 1}]},
		{"name": "sunflower", "dur": 210, "in": [{"count": 1, "item": "minecraft:sunflower", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:sunflower", "count": 1}]},
		{"name": "sweet_berries", "dur": 420, "in": [{"count": 1, "item": "minecraft:sweet_berries", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:sweet_berries", "count": 1}]},
		{"name": "torchflower", "dur": 420, "in": [{"count": 1, "item": "minecraft:torchflower_seeds", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 500}], "out": [{"item": "minecraft:torchflower", "count": 1}]},
		{"name": "vitriol_berries", "dur": 420, "in": [{"count": 1, "item": "ltxi:vitriol_berries", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "ltxi:vitriol_berries", "count": 1}]},
		{"name": "warped_fungus", "dur": 210, "in": [{"count": 1, "item": "minecraft:warped_fungus", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:warped_fungus", "count": 1}]},
		{"name": "warped_stem", "dur": 420, "in": [{"count": 1, "item": "minecraft:warped_fungus", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1000}], "out": [{"item": "minecraft:warped_stem", "count": 4}]},
		{"name": "warped_wart_block", "dur": 210, "in": [{"count": 1, "item": "minecraft:warped_fungus", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 1500}], "out": [{"item": "minecraft:warped_wart_block", "count": 2}]},
		{"name": "wheat", "dur": 420, "in": [{"count": 1, "item": "minecraft:wheat_seeds", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 250}], "out": [{"item": "minecraft:wheat", "count": 1}]},
		{"name": "white_tulip", "dur": 210, "in": [{"count": 1, "item": "minecraft:white_tulip", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 125}], "out": [{"item": "minecraft:white_tulip", "count": 1}]},
		{"name": "wither_rose", "dur": 420, "in": [{"count": 1, "item": "minecraft:wither_rose", "chance": 0.0}], "fl": [{"fluid": "minecraft:water", "amount": 500}], "out": [{"item": "minecraft:wither_rose", "count": 1}]}
	]

	for (var i = 0; i < RECIPES.length; i++) {
		var r = RECIPES[i]
		try {
			var inputs = { item: [], fluid: [], forge_energy: [{ content: FE, perTick: true }] }
			for (var a = 0; a < r.in.length; a++) {
				var it = r.in[a]
				var c = {}
				if (it.item) c.item = it.item; else c.tag = it.tag
				c.count = it.count
				var e = { content: c }
				// 2026-12-28 修复：输入不写 chance（原来把原版 chance=0.0 当成「概率输入」写进输入，JEI/校验误判为 0% 输入）
				if (it.chance > 0 && it.chance < 1) e.chance = it.chance
				inputs.item.push(e)
			}
			for (var b = 0; b < r.fl.length; b++) {
				var f = r.fl[b]
				inputs.fluid.push({ content: { fluid: f.fluid, amount: f.amount } })
			}
			var outputs = { item: [] }
			for (var k = 0; k < r.out.length; k++) {
				outputs.item.push({ content: { item: r.out[k].item, count: r.out[k].count } })
			}
			event.custom({
				type: TYPE,
				priority: 0,
				duration: r.dur,
				inputs: inputs,
				outputs: outputs
			}).id('new_horizoncore:garden_mirror/' + r.name)
			ok++
		} catch (e) {
			failed.push(r.name + ' :: ' + e)
		}
	}
	console.info('[生物培养温室] LTX 园艺机镜像配方 ' + ok + '/' + RECIPES.length + ' 条（功率 1024 FE/t，时长 ×0.7）')
	if (failed.length > 0) console.error('[生物培养温室] 镜像配方失败：' + failed.join(' | '))
})
