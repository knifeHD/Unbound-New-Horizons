// ============================================================
// HV 自动驾驶火箭电脑（unbound:module_autopilot_computer_hv）配方（2026-12-27 用户定稿）
//   机器：精英电路芯片自动装配机 ltxi:auto_fabricator（ltxi:fabricating，无流体槽→焊锡用瓶装）
//   摆法与 LV 高级装配机配方同级升阶（用户选 A）：
//     LV：高级电路芯片(#c:circuits/mv)×4 + 航电校准器×1 + SAS校准器×1
//         + 电脑CPU×4 + 电脑内存条×8 + 电脑GPU×2 + 焊锡 40mB（400t）
//     HV：精英电路芯片 ltxi:t3_circuit×4 + 航电校准器×1 + SAS校准器×1
//         + 高级电脑CPU×4 + 原电脑内存条×8 + 高级电脑GPU×2 + 焊锡瓶×4(=40mB)
//   编程电路：固定 33 号（LTXCircuitAssignments 的 PIN33_ID；需重启新 jar）
//   能量：548×400×(1+0.08×6+0.02×17) + 40×200 = 406944 FE
// ============================================================
ServerEvents.recipes(event => {
	event.remove({ id: 'unbound:module_autopilot_computer_hv' })
	event.remove({ id: 'kubejs:fabricating/module_autopilot_computer_hv' })
	event.remove({ output: 'unbound:module_autopilot_computer_hv' })
	event.custom({
		type: 'ltxi:fabricating',
		group: 'elite_chip_auto',
		energy_required: 406944,
		ingredients: [
			{ item: 'ltxi:t3_circuit', count: 4 },                              // 精英电路芯片
			{ item: 'unbound:avionics', count: 1 },                             // 航电校准器
			{ item: 'kubejs:sas_calibrator', count: 1 },                        // SAS 校准器
			{ item: 'new_horizoncore:advanced_computer_cpu', count: 4 },        // 高级电脑CPU
			{ item: 'kubejs:computer_ram', count: 8 },                          // 原电脑内存条
			{ item: 'new_horizoncore:advanced_computer_gpu', count: 2 },        // 高级电脑GPU
			{ item: 'kubejs:solder_bottle', count: 4 }                          // 瓶装焊锡 ×4 = 40mB
		],
		result: { count: 1, id: 'unbound:module_autopilot_computer_hv' }
	}).id('kubejs:fabricating/module_autopilot_computer_hv')
	console.info('[HV自动驾驶电脑] 精英自动装配机配方已注册：33 号电路 / 406944 FE（精英电路芯片 + 高级电脑CPU/GPU）')
})
