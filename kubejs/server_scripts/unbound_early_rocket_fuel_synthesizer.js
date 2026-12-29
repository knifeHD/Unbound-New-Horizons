// ============================================================
// 初代火箭燃料合成机 · 机器本体配方（2026-12-25 用户定稿）
//   机器：高级装配机 unbound:advanced_assembling
//   材料：高级力场发生器 ×1
//        + 高级现代化机器外壳 ×1（kubejs:elite_machine_casing）
//        + 电动活塞 ×2（基础 kubejs:basic_electric_piston）
//        + 传送带 ×1（基础 kubejs:basic_conveyor_belt）
//        + 电动泵 ×1（基础 kubejs:basic_electric_pump）
//        + 超高压线圈 ×6（kubejs:uhv_coil）
//        + 液态焊锡 250 mB（kubejs:liquid_solder）
//   编程电路：固定 #15（见 CircuitAssignments.pinnedOf）
//   工时/功率：未指定，按其含高精度件（uhv_coil）取 352 FE/t（320×1.1）、工时 400t
// ============================================================
ServerEvents.recipes(event => {
	var ID = 'unbound:advanced_assembling/early_rocket_fuel_synthesizer'
	event.remove({ id: ID })
	event.remove({ output: 'new_horizoncore:early_rocket_fuel_synthesizer' })
	event.custom({
		type: 'unbound:advanced_assembling',
		priority: 0,
		duration: 400,
		inputs: {
			item: [
				{ content: { item: 'kubejs:advanced_force_field_generator', count: 1 } }, // 高级力场发生器 ×1
				{ content: { item: 'kubejs:elite_machine_casing', count: 1 } },           // 高级现代化机器外壳 ×1
				{ content: { item: 'kubejs:basic_electric_piston', count: 2 } },          // 电动活塞 ×2
				{ content: { item: 'kubejs:basic_conveyor_belt', count: 1 } },            // 传送带 ×1
				{ content: { item: 'kubejs:basic_electric_pump', count: 1 } },            // 电动泵 ×1
				{ content: { item: 'kubejs:uhv_coil', count: 6 } }                        // 超高压线圈 ×6
			],
			fluid: [
				{ content: { fluid: 'kubejs:liquid_solder', amount: 250 } }               // 液态焊锡 250 mB
			],
			forge_energy: [{ content: 352, perTick: true }]
		},
		outputs: {
			item: [{ content: { item: 'new_horizoncore:early_rocket_fuel_synthesizer', count: 1 } }]
		}
	}).id(ID)

	console.info('[初代火箭燃料合成机] 本体配方已注册（高级装配机）：高级力场发生器1+高级机壳1+电动活塞2+传送带1+电动泵1+超高压线圈6+焊锡250mB（400t/352FE·t，电路#15）')
})
