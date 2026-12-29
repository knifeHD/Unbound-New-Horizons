// ============================================================
// 酸性生物质：移植到 MEK 粉碎机（2026-12-17 用户定稿）
//
//   原配方：ltxi:grinding  ltxi:vitriol_berries ×1 → ltxi:acidic_biomass ×1
//           （LTX 研磨机，10s/200t，见 ltxi jar data/ltxi/recipe/grinding/acidic_biomass.json）
//   本脚本：把同一条 1:1 配方移植到 MEK 粉碎机（mekanism:crushing），
//           LT 研磨机原配方保留，玩家可任选其一。
//
//   server 脚本，/reload 即可生效。
// ============================================================
ServerEvents.recipes(event => {
	var BERRY = 'ltxi:vitriol_berries'
	var BIOMASS = 'ltxi:acidic_biomass'

	event.custom({
		type: 'mekanism:crushing',
		input: { count: 1, item: BERRY },
		output: { count: 1, id: BIOMASS }
	}).id('unbound:crushing/vitriol_berries_to_acidic_biomass')

	console.info('[酸性生物质] MEK粉碎机移植：硫酸浆果×1 → 酸性生物质×1（1:1，LT研磨机原配方保留）')
})
