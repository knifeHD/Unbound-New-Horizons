// ============================================================
// 多倍体果实系列（2026-12-28 用户定稿 · 首批 3 件）
//
//   多倍体月露果   ← kubejs:item/moondew_fruit（月露果）
//   多倍体强酸梅   ← ltxi:item/vitriol_berries（LTX 译名「强酸莓」）
//   多倍体电浆果   ← ltxi:item/spark_fruit（电浆果）
//
//   贴图在各自原果 16px 像素画基础上做鼓胀变形，保留原色阶、描边与蒂叶结构，
//   仅整体更饱满鼓胀；当前只注册物品与贴图，暂不配产出配方。
//   ⚠ startup 物品：新增需【完整重启】，/reload 无效。
// ============================================================
StartupEvents.registry('item', event => {
	event.create('polyploid_moondew_fruit')
		.displayName('多倍体月露果')
		.texture('kubejs:item/polyploid_moondew_fruit')
		.maxStackSize(64)

	event.create('polyploid_vitriol_berries')
		.displayName('多倍体强酸梅')
		.texture('kubejs:item/polyploid_vitriol_berries')
		.maxStackSize(64)

	event.create('polyploid_spark_fruit')
		.displayName('多倍体电浆果')
		.texture('kubejs:item/polyploid_spark_fruit')
		.maxStackSize(64)
})

StartupEvents.modifyCreativeTab('new_horizoncore:materials', event => {
	event.add(Item.of('kubejs:polyploid_moondew_fruit'))
	event.add(Item.of('kubejs:polyploid_vitriol_berries'))
	event.add(Item.of('kubejs:polyploid_spark_fruit'))
})

console.info('[多倍体果实] 已注册 3 件多倍体果实（月露果 / 强酸梅 / 电浆果）')
