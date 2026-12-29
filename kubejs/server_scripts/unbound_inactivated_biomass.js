// ============================================================
// 失活生物废料回收（2026-12-28 用户定稿）
//   失活材料并非完全无用：用 MEK 化学转化室（mekanism:chemical_conversion）
//   压制成 MEK 生物质化学品 mekanism:bio，可继续走 mekanism:bio → 生物燃料 / 发电链。
//   普通档废料 10 mB/个，冻干档废料 20 mB/个。
// ============================================================
ServerEvents.recipes(event => {
	const N = 'new_horizoncore:'
	const BIO = 'mekanism:bio'

	const normal = [
		'inactivated_culture_vial',
		'inactivated_pure_culture',
		'inactivated_engineered_culture',
		'inactivated_cryo_enzyme',
		'inactivated_culture',
		'inactivated_enzyme'
	]
	const dried = [
		'inactivated_freeze_dried_culture',
		'inactivated_freeze_dried_enzyme'
	]

	for (const id of normal) {
		event.custom({
			type: 'mekanism:chemical_conversion',
			input: { count: 1, item: N + id },
			output: { amount: 10, id: BIO }
		}).id('unbound:chemical_conversion/' + id + '_to_bio')
	}
	for (const id of dried) {
		event.custom({
			type: 'mekanism:chemical_conversion',
			input: { count: 1, item: N + id },
			output: { amount: 20, id: BIO }
		}).id('unbound:chemical_conversion/' + id + '_to_bio')
	}

	console.info('[失活废料回收] ' + (normal.length + dried.length) + ' 条 MEK 化学转化室配方 → mekanism:bio')
})
