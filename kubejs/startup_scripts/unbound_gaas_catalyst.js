// ============================================================
// 砷化镓高温提取催化剂（startup，2026-12-18 用户定稿）
//
//   用途：HTR 高温反应炉「铝土矿 → 砷化镓粉」高温提取配方的专用催化剂。
//   与苯/甲苯精馏催化剂同规格：放入机器不消耗（chance:0.0）。
//   获取配方（单独一条，LV 阶段）在 server_scripts/unbound_gaas_extraction.js。
//
//   ⚠ startup 物品：新增必须【完整重启】游戏，/reload 无效。
// ============================================================
StartupEvents.registry('item', event => {
	event.create('gaas_catalyst')
		.displayName('砷化镓提取催化剂')
		.texture('kubejs:item/gaas_catalyst')
		.maxStackSize(64)
})

StartupEvents.modifyCreativeTab('new_horizoncore:materials', event => {
	event.add(Item.of('kubejs:gaas_catalyst'))
})

console.info('[GaAs] 已注册 gaas_catalyst（砷化镓提取催化剂，材料页）')
