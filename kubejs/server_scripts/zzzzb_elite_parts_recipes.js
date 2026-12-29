// ============================================================
// 5N 复合合金 / 718 合金 四件套 · 精英高端机器专属加工配方（2026-12-29）
//
//   口径：与高级款四件套「同一样的配方」结构，但仅注册精英高端机器类型，
//         高级档原配方原样保留，两套并行；功率/工时按精英高端标准
//         （相对对照的高级配方：forge_energy ×4、duration ×0.6，见 zzzz_elite_high_bridge.js）。
//
//   对照高级款（均保留不动）：
//     718 板 = advanced_pressing  256t / 320FE  + IE板模具(不消耗) → 1板
//     718 棒 = advanced_lathe     400t / 400FE  → 2棒
//     718 环 = advanced_pressing  320t / 400FE  + kubejs:ring_mold(不消耗) → 2环
//     718 滚珠 = mekanism:sawing  1锭 → 2滚珠（无精英高端对应机器）
//
//   ⚠ 718 板 / 棒 / 环 三条高级配方已由 zzzz_elite_high_bridge.js 自动派生出
//     unbound:elite_pressing / unbound:elite_lathe 精英版（154t/1280FE、240t/1600FE、
//     192t/1600FE），本脚本不重复注册，避免覆盖或冲突。
//     本脚本只补「桥无法覆盖」的部分：
//       · 5N 复合合金板 / 杆 / 环 / 滚珠（此前高级、精英均无配方）
//       · 718 合金滚珠的精英高端专属版本（高级版走 MEK 锯木机，不在桥映射内）
//
//   滚珠选用精英高端激光切割机 unbound:elite_laser_cutting：
//     与车床（杆/棒）、冲压机（板/环）设备分离，不产生同输入抢方；
//     对应高级档 400t/400FE → 精英 240t/1600FE。
//
//   ⚠ 纯 server 脚本，/reload 生效；不改动任何已注册的高级配方。
// ============================================================
ServerEvents.recipes(event => {
	if (Platform.mods['unbound'] == null) return

	var N = 'new_horizoncore:'
	var K = 'kubejs:'
	var PRESS = 'unbound:elite_pressing'
	var LATHE = 'unbound:elite_lathe'
	var LASER = 'unbound:elite_laser_cutting'
	var MOLD_PLATE = 'immersiveengineering:mold_plate'
	var MOLD_RING = K + 'ring_mold'

	var ITEM = function (id, count) { return { content: { item: id, count: count || 1 } } }
	var MOLD = function (id) { return { content: { item: id, count: 1 }, chance: 0.0 } }
	var FE = function (v) { return [{ content: v, perTick: true }] }

	function elite(type, id, duration, fe, items, outId, outCount) {
		event.remove({ type: type, output: outId })
		event.custom({
			type: type,
			priority: 0,
			duration: duration,
			inputs: {
				item: items,
				forge_energy: FE(fe)
			},
			outputs: {
				item: [ITEM(outId, outCount || 1)]
			}
		}).id(id)
	}

	// ── 5N 复合合金四件套（原料：new_horizoncore:5n_composite_alloy）──
	// 板：对照 718 板 256t/320FE → 154t/1280FE，1 锭 + IE板模具 → 2 板（与环/杆/滚珠同为 1 出 2）
	elite(PRESS, 'unbound:elite_pressing/5n_composite_alloy_plate', 154, 1280,
		[ITEM(N + '5n_composite_alloy', 1), MOLD(MOLD_PLATE)],
		N + '5n_composite_alloy_plate', 2)

	// 环：对照 718 环 320t/400FE → 192t/1600FE，1 锭 + 环模具 → 2 环
	elite(PRESS, 'unbound:elite_pressing/5n_composite_alloy_ring', 192, 1600,
		[ITEM(N + '5n_composite_alloy', 1), MOLD(MOLD_RING)],
		N + '5n_composite_alloy_ring', 2)

	// 杆：对照 718 棒 400t/400FE → 240t/1600FE，1 锭 → 2 杆
	elite(LATHE, 'unbound:elite_lathe/5n_composite_alloy_rod', 240, 1600,
		[ITEM(N + '5n_composite_alloy', 1)],
		N + '5n_composite_alloy_rod', 2)

	// 滚珠：对照 718 棒/环档 400t/400FE → 240t/1600FE，1 锭 → 2 滚珠
	elite(LASER, 'unbound:elite_laser_cutting/5n_composite_alloy_ball', 240, 1600,
		[ITEM(N + '5n_composite_alloy', 1)],
		N + '5n_composite_alloy_ball', 2)

	// ── 718 合金滚珠：精英高端专属版本（高级 MEK 锯木机配方保留并行）──
	elite(LASER, 'unbound:elite_laser_cutting/alloy_718_ball', 240, 1600,
		[ITEM(K + 'alloy_718', 1)],
		K + 'alloy_718_ball', 2)

	console.info('[精英高端四件套] 5N板/环/杆/滚珠 + 718滚珠 = 5 条精英专属配方已注册' +
		'（板154t/1280FE；环192t/1600FE；杆/滚珠240t/1600FE；718板/棒/环桥接版已存在不重复）')
})
