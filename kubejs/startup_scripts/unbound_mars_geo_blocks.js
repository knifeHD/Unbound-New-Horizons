// ============================================================
// unbound_mars_geo_blocks.js — 火星 13 类真实地貌群系专属方块
// 2026-12-25：按三球重画新风格（低饱和细颗粒斑驳 + 真实沉积/火山结构）
//   mars_sandstone / mars_sandstone_red  砂岩（交错层 / 红砂岩层理）
//   mars_sediment / mars_mudstone        湖相沉积物 / 泥岩（细密水平纹层）
//   mars_salt_crust                      盐壳（多边形干裂）
//   mars_basalt_flow / mars_basalt_crust 绳状熔岩流 / 冷却熔岩壳
//   mars_impact_breccia / mars_ejecta    撞击角砾岩 / 溅射物
//   mars_gravel                          砾漠风蚀砾石
//   mars_chaos_block                     混沌坍塌岩块
//   mars_scree                           坡积碎石
// ⚠ startup 改动需完整重启游戏生效
// ============================================================

StartupEvents.registry('block', event => {
	event.create('mars_sandstone')
		.texture('kubejs:block/mars_sandstone')
		.texture('particle', 'kubejs:block/mars_sandstone')
		.hardness(1.0).resistance(1.5).soundType('stone')

	event.create('mars_sandstone_red')
		.texture('kubejs:block/mars_sandstone_red')
		.texture('particle', 'kubejs:block/mars_sandstone_red')
		.hardness(1.0).resistance(1.5).soundType('stone')

	event.create('mars_sediment')
		.texture('kubejs:block/mars_sediment')
		.texture('particle', 'kubejs:block/mars_sediment')
		.hardness(0.6).resistance(0.8).soundType('gravel')

	event.create('mars_mudstone')
		.texture('kubejs:block/mars_mudstone')
		.texture('particle', 'kubejs:block/mars_mudstone')
		.hardness(0.9).resistance(1.2).soundType('stone')

	event.create('mars_salt_crust')
		.texture('kubejs:block/mars_salt_crust')
		.texture('particle', 'kubejs:block/mars_salt_crust')
		.hardness(0.5).resistance(0.6).soundType('gravel')

	event.create('mars_basalt_flow')
		.texture('kubejs:block/mars_basalt_flow')
		.texture('particle', 'kubejs:block/mars_basalt_flow')
		.hardness(1.5).resistance(3.0).soundType('stone')

	event.create('mars_basalt_crust')
		.texture('kubejs:block/mars_basalt_crust')
		.texture('particle', 'kubejs:block/mars_basalt_crust')
		.hardness(1.8).resistance(4.0).soundType('stone')

	event.create('mars_impact_breccia')
		.texture('kubejs:block/mars_impact_breccia')
		.texture('particle', 'kubejs:block/mars_impact_breccia')
		.hardness(1.2).resistance(2.0).soundType('stone')

	event.create('mars_ejecta')
		.texture('kubejs:block/mars_ejecta')
		.texture('particle', 'kubejs:block/mars_ejecta')
		.hardness(0.8).resistance(1.0).soundType('gravel')

	event.create('mars_gravel')
		.texture('kubejs:block/mars_gravel')
		.texture('particle', 'kubejs:block/mars_gravel')
		.hardness(0.6).resistance(0.8).soundType('gravel')

	event.create('mars_chaos_block')
		.texture('kubejs:block/mars_chaos_block')
		.texture('particle', 'kubejs:block/mars_chaos_block')
		.hardness(1.2).resistance(1.8).soundType('stone')

	event.create('mars_scree')
		.texture('kubejs:block/mars_scree')
		.texture('particle', 'kubejs:block/mars_scree')
		.hardness(0.7).resistance(0.9).soundType('gravel')

	// 奥林匹斯山专属：盾坡绳状熔岩玄武岩 / 山顶破火山口火山灰晨霜
	event.create('mars_olympus_basalt')
		.texture('kubejs:block/mars_olympus_basalt')
		.texture('particle', 'kubejs:block/mars_olympus_basalt')
		.hardness(1.6).resistance(3.2).soundType('stone')

	event.create('mars_olympus_ash')
		.texture('kubejs:block/mars_olympus_ash')
		.texture('particle', 'kubejs:block/mars_olympus_ash')
		.hardness(0.5).resistance(0.7).soundType('gravel')
})
