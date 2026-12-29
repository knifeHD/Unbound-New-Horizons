// ============================================================
// unbound_pge_ores.js — 铂族元素矿物方块（2026-12-24）
// 砷铂矿 sperrylite_ore (PtAs2)：锡白色金属矿物，铜镍硫化物母岩
// 材质按月球 12-08 重画版同款风格绘制（低饱和细颗粒斑驳 + 细碎金属矿点），
// 与 unbound:osmiridium_ore 的新重画材质同系列。
// 两者均挂在创造页「UNBOUND-新视野：世界」(new_horizoncore:worlds)。
// ⚠ startup 改动需完整重启游戏生效
// ============================================================

StartupEvents.registry('block', event => {
	event.create('sperrylite_ore')
		.texture('kubejs:block/sperrylite_ore')
		.texture('particle', 'kubejs:block/sperrylite_ore')
		.hardness(3.0)
		.resistance(3.0)
		.soundType('stone')
})
