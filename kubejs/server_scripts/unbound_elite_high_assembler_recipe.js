// ============================================================
// 精英高端装配机 本体合成配方（2026-12-26）
//
//   机器：unbound:elite_high_assembler（JAR 内 Java 原生 MBD2 方块）
//   摆法沿用包内机器控制器惯例（四角=板材、上下中线=紧固/核心、左右中线=功能件、中心=核心）：
//     顶行 = 718 合金板 + 精英高端机器外壳（盖）+ 718 合金板
//     中行 = 精英机械臂 + 精英电路芯片（心）+ 精英机械臂
//     底行 = 精英传送带 + 极高压线圈 + 精英传送带
//   材料（9 件，正好铺满 3x3）：
//     2× kubejs:alloy_718_plate        718 合金板
//     1× new_horizoncore:elite_high_casing  精英高端机器外壳
//     2× new_horizoncore:elite_robot_arm    精英机械臂
//     1× ltxi:t3_circuit               精英电路芯片
//     2× new_horizoncore:elite_conveyor     精英传送带
//     1× new_horizoncore:extreme_hv_coil    极高压线圈
// ============================================================
ServerEvents.recipes(event => {
	event.remove({ output: 'unbound:elite_high_assembler', type: 'minecraft:crafting_shaped' })
	event.remove({ output: 'unbound:elite_high_assembler', type: 'minecraft:crafting_shapeless' })

	event.shaped('unbound:elite_high_assembler', [
		'PAP',
		'MCM',
		'BSB'
	], {
		P: 'kubejs:alloy_718_plate',                  // 718 合金板 ×2（顶行两侧）
		A: 'new_horizoncore:elite_high_casing',       // 精英高端机器外壳 ×1（顶盖）
		M: 'new_horizoncore:elite_robot_arm',         // 精英机械臂 ×2（中行两侧）
		C: 'ltxi:t3_circuit',                         // 精英电路芯片 ×1（正中心）
		B: 'new_horizoncore:elite_conveyor',          // 精英传送带 ×2（底行两侧）
		S: 'new_horizoncore:extreme_hv_coil'          // 极高压线圈 ×1（底部核心）
	}).id('unbound:machine/elite_high_assembler')

	console.info('[精英高端装配机] 本体配方已注册：718板×2 + 精英高端外壳×1 + 精英机械臂×2 + 精英电路芯片×1 + 精英传送带×2 + 极高压线圈×1')
})
