// ============================================================
// 林业（Forestry）配方调整
//
// 2026-12-26：坚固外壳（forestry:sturdy_casing）
//   原配方：8 个青铜锭（3x3 空心）→ 改为
//   中间 1 个 EIO 虚空框架（enderio:void_chassis）+ 上下左右 4 个铜锭（十字形）
//   ============================================================
ServerEvents.recipes(event => {
	event.remove({ id: 'forestry:sturdy_casing' })

	event.shaped('forestry:sturdy_casing', [
		' C ',
		'CVC',
		' C '
	], {
		C: '#c:ingots/copper',
		V: 'enderio:void_chassis'
	}).id('unbound:forestry/sturdy_casing_void_frame')

	console.info('[林业配方] 坚固外壳改为：虚空框架×1（中）+ 铜锭×4（上下左右）')
})
