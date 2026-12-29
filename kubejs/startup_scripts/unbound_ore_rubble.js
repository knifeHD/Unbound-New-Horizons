// ============================================================
// 地表矿脉指示碎石（格雷式）2026-12-18
//
// - 每个矿种一套碎石方块：kubejs:rubble_<mineral>
// - 完整立方体方块（有碰撞体积），像原版地表露头矿一样嵌在地表方块里
// - 破坏掉落对应「污浊矿粉」
// - 由 unbound_ore_rubble 相关 placed_feature 在陆地地表生成（水面/冰面不生成）
// ============================================================

var RUBBLE_MINERALS = [
	'coal', 'iron', 'copper', 'gold', 'redstone', 'lapis', 'diamond', 'tin',
	'natron', 'aluminum', 'lead', 'silver', 'nickel', 'uranium', 'cobalt',
	'vanadium', 'tellurium', 'sulfur', 'tungsten', 'manganese', 'niobium', 'ilmenite', 'selenite', 'perchlorate', 'olivine', 'galena', 'bismuth', 'brimstone', 'sperrylite', 'osmiridium'
]

// 新增 5 种污浊矿粉（其余矿种复用 MEK/自造污浊粉）
var RUBBLE_NEW_DUSTS = [
	'dirty_dust_coal', 'dirty_dust_redstone', 'dirty_dust_lapis',
	'dirty_dust_diamond', 'dirty_dust_sulfur'
]

StartupEvents.registry('item', event => {
	RUBBLE_NEW_DUSTS.forEach(id => {
		event.create(id)
			.texture('kubejs:item/' + id)
			.maxStackSize(64)
	})
})

StartupEvents.registry('block', event => {
	RUBBLE_MINERALS.forEach(m => {
		event.create('rubble_' + m)
			.texture('kubejs:block/rubble_' + m)
			.texture('particle', 'kubejs:block/rubble_' + m)
			.hardness(0.5)
			.resistance(0.5)
			.soundType('gravel')
	})
})

console.info('[矿脉碎石] 注册 30 种地表碎石层 + 5 种污浊矿粉')
