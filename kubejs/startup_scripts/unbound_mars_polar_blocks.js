// ============================================================
// unbound_mars_polar_blocks.js — 火星南北极冠巨型生物群系专属方块
// 2026-12-24：按三球重画新风格（低饱和细颗粒斑驳 + 斜向冰晶/水平层理）
//   mars_polar_snow       极冠雪地       —— 极冠本体（平坦宽阔、山坡起伏的雪地）
//   mars_glacier_ice      冰川冰         —— 冻土冰川 / 中纬度冰舌表层
//   mars_glacier_ice_deep 深层冰川冰     —— 冰川压密深层与冰壁
//   mars_polar_strata     极地层状岩     —— 螺旋凹谷阶地浅层
//   mars_polar_strata_dark 极地暗层岩    —— 层状沉积暗带 / 裂缝露岩
//   mars_permafrost       永久冻土       —— 热收缩巨型多边形表土
//   ancient_frozen_creature        远古冰冻生物结块   —— 冰川冰内清晰虫形（组合小矿团）
//   ancient_frozen_pseudo_creature 远古冰冻疑生物结块 —— 冰川冰内模糊疑影（组合小矿团）
// worldgen 覆盖：kubejs/data/unbound/{dimension,worldgen}/
//   dimension/mars.json 使用 new_horizoncore:polar_cap_biome_source
// ⚠ startup 改动需完整重启游戏生效
// ============================================================

StartupEvents.registry('block', event => {
	event.create('mars_polar_snow')
		.texture('kubejs:block/mars_polar_snow')
		.texture('particle', 'kubejs:block/mars_polar_snow')
		.hardness(0.5)
		.resistance(0.5)
		.soundType('gravel')

	event.create('mars_glacier_ice')
		.texture('kubejs:block/mars_glacier_ice')
		.texture('particle', 'kubejs:block/mars_glacier_ice')
		.hardness(0.6)
		.resistance(0.8)
		.soundType('glass')

	event.create('mars_glacier_ice_deep')
		.texture('kubejs:block/mars_glacier_ice_deep')
		.texture('particle', 'kubejs:block/mars_glacier_ice_deep')
		.hardness(1.2)
		.resistance(2.0)
		.soundType('glass')

	event.create('mars_polar_strata')
		.texture('kubejs:block/mars_polar_strata')
		.texture('particle', 'kubejs:block/mars_polar_strata')
		.hardness(1.0)
		.resistance(1.5)
		.soundType('stone')

	event.create('mars_polar_strata_dark')
		.texture('kubejs:block/mars_polar_strata_dark')
		.texture('particle', 'kubejs:block/mars_polar_strata_dark')
		.hardness(1.3)
		.resistance(2.0)
		.soundType('stone')

	event.create('mars_permafrost')
		.texture('kubejs:block/mars_permafrost')
		.texture('particle', 'kubejs:block/mars_permafrost')
		.hardness(0.8)
		.resistance(1.0)
		.soundType('gravel')

	// 冻土冰川组合小矿团：冰封远古生物结块 / 疑生物结块
	event.create('ancient_frozen_creature')
		.texture('kubejs:block/ancient_frozen_creature')
		.texture('particle', 'kubejs:block/ancient_frozen_creature')
		.hardness(0.7)
		.resistance(1.0)
		.soundType('glass')

	event.create('ancient_frozen_pseudo_creature')
		.texture('kubejs:block/ancient_frozen_pseudo_creature')
		.texture('particle', 'kubejs:block/ancient_frozen_pseudo_creature')
		.hardness(0.7)
		.resistance(1.0)
		.soundType('glass')
})
