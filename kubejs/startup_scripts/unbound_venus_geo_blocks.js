// ============================================================
// unbound_venus_geo_blocks.js — 金星 10 类 Magellan 地貌 + 麦克斯韦山脉专属方块
// 2026-12-25：低饱和细颗粒斑驳 + 真实火山/构造岩性结构
//   venus_tessera_fold     双向褶皱镶嵌岩
//   venus_corona_ring      冕环碎裂岩
//   venus_lava_ropy        绳状熔岩
//   venus_sulfur_plate     硫磺壳板
//   venus_shield_basalt    盾坡放射流纹玄武岩
//   venus_chasma_scarp     裂谷陡崖层理岩
//   venus_pancake_dome     煎饼穹丘平顶龟裂岩
//   venus_crater_breccia   撞击角砾岩
//   venus_canali_bank      熔岩河道堤岩
//   venus_highland_rock    高地变质片理岩（Maxwell Montes 高反射率）
//   venus_arachnoid_vein   蛛网岩脉岩
//   venus_ash_plain        火山灰平原
// ⚠ startup 改动需完整重启游戏生效
// ============================================================

StartupEvents.registry('block', event => {
	event.create('venus_tessera_fold')
		.texture('kubejs:block/venus_tessera_fold')
		.texture('particle', 'kubejs:block/venus_tessera_fold')
		.hardness(1.5).resistance(2.5).soundType('stone')

	event.create('venus_corona_ring')
		.texture('kubejs:block/venus_corona_ring')
		.texture('particle', 'kubejs:block/venus_corona_ring')
		.hardness(1.3).resistance(2.0).soundType('stone')

	event.create('venus_lava_ropy')
		.texture('kubejs:block/venus_lava_ropy')
		.texture('particle', 'kubejs:block/venus_lava_ropy')
		.hardness(1.4).resistance(2.8).soundType('stone')

	event.create('venus_sulfur_plate')
		.texture('kubejs:block/venus_sulfur_plate')
		.texture('particle', 'kubejs:block/venus_sulfur_plate')
		.hardness(0.6).resistance(0.9).soundType('gravel')

	event.create('venus_shield_basalt')
		.texture('kubejs:block/venus_shield_basalt')
		.texture('particle', 'kubejs:block/venus_shield_basalt')
		.hardness(1.6).resistance(3.2).soundType('stone')

	event.create('venus_chasma_scarp')
		.texture('kubejs:block/venus_chasma_scarp')
		.texture('particle', 'kubejs:block/venus_chasma_scarp')
		.hardness(1.7).resistance(3.0).soundType('stone')

	event.create('venus_pancake_dome')
		.texture('kubejs:block/venus_pancake_dome')
		.texture('particle', 'kubejs:block/venus_pancake_dome')
		.hardness(1.2).resistance(2.0).soundType('stone')

	event.create('venus_crater_breccia')
		.texture('kubejs:block/venus_crater_breccia')
		.texture('particle', 'kubejs:block/venus_crater_breccia')
		.hardness(1.1).resistance(1.8).soundType('stone')

	event.create('venus_canali_bank')
		.texture('kubejs:block/venus_canali_bank')
		.texture('particle', 'kubejs:block/venus_canali_bank')
		.hardness(1.3).resistance(2.2).soundType('stone')

	event.create('venus_highland_rock')
		.texture('kubejs:block/venus_highland_rock')
		.texture('particle', 'kubejs:block/venus_highland_rock')
		.hardness(2.0).resistance(4.0).soundType('stone')

	event.create('venus_arachnoid_vein')
		.texture('kubejs:block/venus_arachnoid_vein')
		.texture('particle', 'kubejs:block/venus_arachnoid_vein')
		.hardness(1.3).resistance(2.0).soundType('stone')

	event.create('venus_ash_plain')
		.texture('kubejs:block/venus_ash_plain')
		.texture('particle', 'kubejs:block/venus_ash_plain')
		.hardness(0.5).resistance(0.7).soundType('gravel')
})
