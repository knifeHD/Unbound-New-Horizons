// ============================================================
// unbound_ore_unify.js —— 矿辞彻底统一 · 终版（2026-12-20 用户定稿）
//
// 原则：
//   1) 每个 c:<材料>/<形态> 标签只留【一种】物品（标准件），副物品退出标签；
//   2) 不删任何模组原有配方：按标签吃材料的配方自动改吃标准件；
//      写死副物品 ID 的配方照旧能用（副物品仍存在、仍可 1:1 换回）；
//   3) 所有 1:1 兑换一律走【切石机】（独立配方类型，不会像 shapeless 那样
//      抢走模组自带的「锭→9 粒 / 块→9 锭」单料配方）。
//      ⚠ 玩家反馈「IE 银锭不能直接做银粒，必须先生成 EIO 银锭」的根因就是
//        旧版 shapeless 兑换和 IE 的 ingot→9 nugget 抢同一输入，工作台只命中一条。
//
// 标准件定稿：
//   银 → IE      钢 → IE       青铜 → MEK     铅/铀/锡 → MEK
//   钴 → abyssia（现代铸造厂只保留它的粒/块作钴的粒/块存储，且吃标准锭）
//   铜粒/下界合金粒 → IE
//   钢粉 → IE    锡粉/硫粉/青金石粉/黑曜石粉/石英粉 → MEK
//   木粉 → IE    灰 → Forestry   末影珍珠粉 → AE2   木炭块 → MEK   铁齿轮 → EIO
//   彩色装饰块（Excessive Utilities）退出 c:storage_blocks/{coal,lapis,quartz,redstone}
// ============================================================

ServerEvents.tags('item', event => {
	const REMOVE_ITEM = {
		// ---- 银：统一 IE ----
		'c:ingots/silver': ['enderio_evolution:silver_ingot'],
		'c:nuggets/silver': ['enderio_evolution:silver_nugget'],
		'c:raw_materials/silver': ['enderio_evolution:raw_silver'],
		'c:storage_blocks/silver': ['enderio_evolution:silver_block'],
		'c:storage_blocks/raw_silver': ['enderio_evolution:raw_silver_block'],
		'c:ores/silver': ['enderio_evolution:silver_ore', 'enderio_evolution:deepslate_silver_ore'],
		// ---- 钢：统一 IE（MEK 钢已断源隐藏；现代铸造厂钢退出标签） ----
		'c:ingots/steel': ['mekanism:ingot_steel', 'modernfoundry:steel_ingot'],
		'c:nuggets/steel': ['mekanism:nugget_steel', 'modernfoundry:steel_nugget'],
		'c:dusts/steel': ['mekanism:dust_steel'],
		'c:storage_blocks/steel': ['mekanism:block_steel', 'modernfoundry:steel_block'],
		// ---- 青铜：统一 MEK ----
		'c:ingots/bronze': ['forestry:bronze_ingot'],
		'c:storage_blocks/bronze': ['forestry:bronze_block'],
		// ---- 铅 / 铀 / 锡：统一 MEK（锭/粗矿/矿在 tags.js 已处理，这里补粒/块/粗块/物品矿） ----
		'c:nuggets/lead': ['immersiveengineering:nugget_lead'],
		'c:storage_blocks/lead': ['immersiveengineering:storage_lead'],
		'c:storage_blocks/raw_lead': ['immersiveengineering:raw_block_lead'],
		'c:ores/lead': ['immersiveengineering:ore_lead', 'immersiveengineering:deepslate_ore_lead'],
		'c:nuggets/uranium': ['immersiveengineering:nugget_uranium'],
		'c:storage_blocks/uranium': ['immersiveengineering:storage_uranium'],
		'c:storage_blocks/raw_uranium': ['immersiveengineering:raw_block_uranium'],
		'c:ores/uranium': ['immersiveengineering:ore_uranium', 'immersiveengineering:deepslate_ore_uranium'],
		'c:nuggets/tin': ['forestry:tin_nugget'],
		'c:storage_blocks/tin': ['forestry:tin_block'],
		'c:storage_blocks/raw_tin': ['forestry:raw_tin_block'],
		// ---- 钴：锭/粗钴统一 abyssia；现代铸造厂钴矿退出矿辞与标签（世界生成另关） ----
		'c:ingots/cobalt': ['modernfoundry:cobalt_ingot'],
		'c:raw_materials/cobalt': ['modernfoundry:raw_cobalt'],
		'c:ores/cobalt': ['modernfoundry:cobalt_ore'],
		'c:ore_rates/singular': ['modernfoundry:cobalt_ore'],
		// ---- 粒：统一 IE ----
		'c:nuggets/copper': ['modernfoundry:copper_nugget'],
		'c:nuggets/netherite': ['modernfoundry:netherite_nugget'],
		// ---- 粉 ----
		'c:dusts/tin': ['enderio:powdered_tin'],
		'c:dusts/sulfur': ['immersiveengineering:dust_sulfur'],
		'c:dusts/lapis': ['enderio:powdered_lapis_lazuli'],
		'c:dusts/obsidian': ['enderio:powdered_obsidian'],
		'c:dusts/quartz': ['enderio:powdered_quartz'],
		'c:dusts/wood': ['mekanism:sawdust'],
		'c:dusts/ash': ['supplementaries:ash'],
		'c:dusts/ender_pearl': ['enderio:powdered_ender_pearl'],
		// ---- 其他 ----
		'c:gears/iron': ['forestry:iron_gear'],
		'c:storage_blocks/charcoal': ['forestry:charcoal_block']
	}
	// 标准件兜底挂回（模组自己声明过也再挂一次，防被别的数据包/脚本误删）
	const ADD_ITEM = {
		'c:ingots/silver': 'immersiveengineering:ingot_silver',
		'c:nuggets/silver': 'immersiveengineering:nugget_silver',
		'c:raw_materials/silver': 'immersiveengineering:raw_silver',
		'c:storage_blocks/silver': 'immersiveengineering:storage_silver',
		'c:storage_blocks/raw_silver': 'immersiveengineering:raw_block_silver',
		'c:ingots/steel': 'immersiveengineering:ingot_steel',
		'c:nuggets/steel': 'immersiveengineering:nugget_steel',
		'c:dusts/steel': 'immersiveengineering:dust_steel',
		'c:storage_blocks/steel': 'immersiveengineering:storage_steel',
		'c:ingots/bronze': 'mekanism:ingot_bronze',
		'c:storage_blocks/bronze': 'mekanism:block_bronze',
		'c:ingots/lead': 'mekanism:ingot_lead',
		'c:nuggets/lead': 'mekanism:nugget_lead',
		'c:raw_materials/lead': 'mekanism:raw_lead',
		'c:storage_blocks/lead': 'mekanism:block_lead',
		'c:storage_blocks/raw_lead': 'mekanism:block_raw_lead',
		'c:ingots/uranium': 'mekanism:ingot_uranium',
		'c:nuggets/uranium': 'mekanism:nugget_uranium',
		'c:raw_materials/uranium': 'mekanism:raw_uranium',
		'c:storage_blocks/uranium': 'mekanism:block_uranium',
		'c:storage_blocks/raw_uranium': 'mekanism:block_raw_uranium',
		'c:ingots/tin': 'mekanism:ingot_tin',
		'c:nuggets/tin': 'mekanism:nugget_tin',
		'c:raw_materials/tin': 'mekanism:raw_tin',
		'c:storage_blocks/tin': 'mekanism:block_tin',
		'c:storage_blocks/raw_tin': 'mekanism:block_raw_tin',
		'c:ingots/cobalt': 'abyssia:cobalt_ingot',
		'c:raw_materials/cobalt': 'abyssia:raw_cobalt',
		'c:nuggets/copper': 'immersiveengineering:nugget_copper',
		'c:nuggets/netherite': 'immersiveengineering:nugget_netherite',
		'c:dusts/tin': 'mekanism:dust_tin',
		'c:dusts/sulfur': 'mekanism:dust_sulfur',
		'c:dusts/lapis': 'mekanism:dust_lapis_lazuli',
		'c:dusts/obsidian': 'mekanism:dust_obsidian',
		'c:dusts/quartz': 'mekanism:dust_quartz',
		'c:dusts/wood': 'immersiveengineering:dust_wood',
		'c:dusts/ash': 'forestry:ash',
		'c:dusts/ender_pearl': 'ae2:ender_dust',
		'c:gears/iron': 'enderio:iron_gear',
		'c:storage_blocks/charcoal': 'mekanism:block_charcoal'
	}
	let nr = 0
	for (const tag in REMOVE_ITEM) {
		REMOVE_ITEM[tag].forEach(id => { event.remove(tag, id); nr++ })
	}
	for (const tag in ADD_ITEM) event.add(tag, ADD_ITEM[tag])

	// 彩色装饰块退出通用存储标签（否则「任意染色煤矿块」都能当 9 煤用）
	const COLORS = ['white', 'orange', 'magenta', 'light_blue', 'yellow', 'lime', 'pink', 'gray', 'light_gray', 'cyan', 'purple', 'blue', 'brown', 'green', 'red', 'black']
	let nc = 0
	;['coal', 'lapis', 'quartz', 'redstone'].forEach(k => {
		COLORS.forEach(c => {
			event.remove(`c:storage_blocks/${k}`, `excessive_utilities:colored_${k}_block_${c}`)
			nc++
		})
	})
	console.info(`[矿辞统一] 物品标签：剔除副物品 ${nr} 项、补挂标准件 ${Object.keys(ADD_ITEM).length} 项、彩色装饰块退标签 ${nc} 项`)
})

ServerEvents.tags('block', event => {
	const REMOVE_BLOCK = {
		'c:ores/silver': ['enderio_evolution:silver_ore', 'enderio_evolution:deepslate_silver_ore'],
		'c:ores/lead': ['immersiveengineering:ore_lead', 'immersiveengineering:deepslate_ore_lead'],
		'c:ores/uranium': ['immersiveengineering:ore_uranium', 'immersiveengineering:deepslate_ore_uranium'],
		'c:ores/cobalt': ['modernfoundry:cobalt_ore'],
		'c:ores_in_ground/netherrack': ['modernfoundry:cobalt_ore'],
		'c:ore_rates/singular': ['modernfoundry:cobalt_ore'],
		'c:storage_blocks/silver': ['enderio_evolution:silver_block'],
		'c:storage_blocks/raw_silver': ['enderio_evolution:raw_silver_block'],
		'c:storage_blocks/steel': ['mekanism:block_steel', 'modernfoundry:steel_block'],
		'c:storage_blocks/bronze': ['forestry:bronze_block'],
		'c:storage_blocks/lead': ['immersiveengineering:storage_lead'],
		'c:storage_blocks/uranium': ['immersiveengineering:storage_uranium'],
		'c:storage_blocks/tin': ['forestry:tin_block'],
		'c:storage_blocks/raw_lead': ['immersiveengineering:raw_block_lead'],
		'c:storage_blocks/raw_uranium': ['immersiveengineering:raw_block_uranium'],
		'c:storage_blocks/raw_tin': ['forestry:raw_tin_block'],
		'c:storage_blocks/charcoal': ['forestry:charcoal_block']
	}
	const ADD_BLOCK = {
		'c:ores/silver': 'immersiveengineering:ore_silver',
		'c:ores/lead': 'mekanism:lead_ore',
		'c:ores/uranium': 'mekanism:uranium_ore',
		'c:storage_blocks/silver': 'immersiveengineering:storage_silver',
		'c:storage_blocks/raw_silver': 'immersiveengineering:raw_block_silver',
		'c:storage_blocks/steel': 'immersiveengineering:storage_steel',
		'c:storage_blocks/bronze': 'mekanism:block_bronze',
		'c:storage_blocks/lead': 'mekanism:block_lead',
		'c:storage_blocks/uranium': 'mekanism:block_uranium',
		'c:storage_blocks/tin': 'mekanism:block_tin',
		'c:storage_blocks/raw_lead': 'mekanism:block_raw_lead',
		'c:storage_blocks/raw_uranium': 'mekanism:block_raw_uranium',
		'c:storage_blocks/raw_tin': 'mekanism:block_raw_tin',
		'c:storage_blocks/charcoal': 'mekanism:block_charcoal'
	}
	let nr = 0
	for (const tag in REMOVE_BLOCK) {
		REMOVE_BLOCK[tag].forEach(id => { event.remove(tag, id); nr++ })
	}
	for (const tag in ADD_BLOCK) event.add(tag, ADD_BLOCK[tag])
	const COLORS = ['white', 'orange', 'magenta', 'light_blue', 'yellow', 'lime', 'pink', 'gray', 'light_gray', 'cyan', 'purple', 'blue', 'brown', 'green', 'red', 'black']
	;['coal', 'lapis', 'quartz', 'redstone'].forEach(k => {
		COLORS.forEach(c => event.remove(`c:storage_blocks/${k}`, `excessive_utilities:colored_${k}_block_${c}`))
	})
	console.info(`[矿辞统一] 方块标签：剔除副物品 ${nr} 项、补挂标准件 ${Object.keys(ADD_BLOCK).length} 项`)
})

ServerEvents.recipes(event => {
	// ---- 1:1 兑换全部走切石机（双向）----
	// [标准件, 副物品]；仅矿石/双线环节已在 unbound_ore_chain.js 里登记的方向不重复
	const BIDI = [
		// 银（IE 标准；IE→EIO 锭已在 ore_chain）
		['immersiveengineering:ingot_silver', 'enderio_evolution:silver_ingot'],
		['immersiveengineering:nugget_silver', 'enderio_evolution:silver_nugget'],
		['immersiveengineering:raw_silver', 'enderio_evolution:raw_silver'],
		['immersiveengineering:storage_silver', 'enderio_evolution:silver_block'],
		['immersiveengineering:raw_block_silver', 'enderio_evolution:raw_silver_block'],
		// 钢（IE 标准）
		['immersiveengineering:ingot_steel', 'mekanism:ingot_steel'],
		['immersiveengineering:ingot_steel', 'modernfoundry:steel_ingot'],
		['immersiveengineering:nugget_steel', 'mekanism:nugget_steel'],
		['immersiveengineering:nugget_steel', 'modernfoundry:steel_nugget'],
		['immersiveengineering:dust_steel', 'mekanism:dust_steel'],
		['immersiveengineering:storage_steel', 'mekanism:block_steel'],
		['immersiveengineering:storage_steel', 'modernfoundry:steel_block'],
		// 青铜（MEK 标准）
		['mekanism:ingot_bronze', 'forestry:bronze_ingot'],
		['mekanism:block_bronze', 'forestry:bronze_block'],
		// 铅（MEK 标准；锭/粗矿在 ore_chain）
		['mekanism:nugget_lead', 'immersiveengineering:nugget_lead'],
		['mekanism:block_lead', 'immersiveengineering:storage_lead'],
		['mekanism:block_raw_lead', 'immersiveengineering:raw_block_lead'],
		// 铀（MEK 标准；锭/粗矿在 ore_chain）
		['mekanism:nugget_uranium', 'immersiveengineering:nugget_uranium'],
		['mekanism:block_uranium', 'immersiveengineering:storage_uranium'],
		['mekanism:block_raw_uranium', 'immersiveengineering:raw_block_uranium'],
		// 锡（MEK 标准；锭/粗锡在 ore_chain）
		['mekanism:nugget_tin', 'forestry:tin_nugget'],
		['mekanism:block_tin', 'forestry:tin_block'],
		['mekanism:block_raw_tin', 'forestry:raw_tin_block'],
		// 钴（abyssia 标准；现代铸造厂的粒/块仍是 c:nuggets/cobalt、c:storage_blocks/* 唯一成员，吃标准锭）
		['abyssia:cobalt_ingot', 'modernfoundry:cobalt_ingot'],
		['abyssia:raw_cobalt', 'modernfoundry:raw_cobalt'],
		// 铜粒 / 下界合金粒（IE 标准）
		['immersiveengineering:nugget_copper', 'modernfoundry:copper_nugget'],
		['immersiveengineering:nugget_netherite', 'modernfoundry:netherite_nugget'],
		// 粉
		['mekanism:dust_tin', 'enderio:powdered_tin'],
		['mekanism:dust_sulfur', 'immersiveengineering:dust_sulfur'],
		['mekanism:dust_lapis_lazuli', 'enderio:powdered_lapis_lazuli'],
		['mekanism:dust_obsidian', 'enderio:powdered_obsidian'],
		['mekanism:dust_quartz', 'enderio:powdered_quartz'],
		['immersiveengineering:dust_wood', 'mekanism:sawdust'],
		['forestry:ash', 'supplementaries:ash'],
		['ae2:ender_dust', 'enderio:powdered_ender_pearl'],
		// 其他
		['enderio:iron_gear', 'forestry:iron_gear'],
		['mekanism:block_charcoal', 'forestry:charcoal_block']
	]
	let n = 0
	BIDI.forEach(pair => {
		;[[pair[0], pair[1]], [pair[1], pair[0]]].forEach(d => {
			const out = d[0], inp = d[1]
			event.stonecutting(out, inp)
				.id('kubejs:ore_unify/' + out.replace(/[^a-z0-9]+/g, '_') + '_from_' + inp.replace(/[^a-z0-9]+/g, '_'))
			n++
		})
	})
	console.info(`[矿辞统一] 切石机 1:1 兑换 ${n} 条（双向 ${BIDI.length} 对，不占用工作台配方）`)
})
