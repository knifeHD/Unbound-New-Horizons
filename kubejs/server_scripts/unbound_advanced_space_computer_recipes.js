// ============================================================
// 高级航天电脑 5 件配方（2026-12-27 用户定稿）
//   机器：精英电路芯片自动装配机 ltxi:auto_fabricator（吃 ltxi:fabricating）
//   ⚠ fabricating 只有物品配料（无流体槽）：焊锡用瓶装焊锡 kubejs:solder_bottle（1 瓶 = 10mB）
//   参考旧电脑部件配方（unbound_space_computer_recipes.js / unbound_basic_assembler_recipes.js 机箱）升级：
//     · 精英芯片：unbound:elite_chip_core（精英芯片处理核心）/ ltxi:t3_circuit（§9 精英电路芯片；
//       2026-12-27 用户定：不用精英集成电路 unbound:elite_integrated_circuit，电路一律用精英电路芯片）
//     · 精英高端零件：new_horizoncore:elite_sensor / elite_motor / elite_conveyor / elite_robot_arm
//     · 718 零件：kubejs:alloy_718_plate 等（镍铌基塔合金）
//     · MV 阶段零件：晶体管 / 电容 / 芯片裸片 / 银螺栓 / 铜管 / 环氧电路板（沿用旧链）
//     · 没另做高级版的（内存条/硬盘/电源机箱/屏幕/键盘）继续用原 kubejs 物品
//
//   ① 高级电脑主板：精英芯片处理核心×2 + 精英电路芯片×4 + 晶体管×8 + 电容×12
//        + 718 合金板×3 + 银螺栓×6 + 精英高端传感器×2 + 焊锡瓶×2
//   ② 高级电脑CPU：精英芯片处理核心×4 + 精英电路芯片×2 + 晶体管×16 + 电容×8
//        + 芯片裸片×4 + 718 合金板×2 + 焊锡瓶×1
//   ③ 高级电脑GPU：精英芯片处理核心×2 + 精英电路芯片×3 + 晶体管×12 + 电容×8
//        + 718 合金板×4 + 铜管×4 + 精英高端马达×2
//   ④ 高级航天电脑机箱：高级主板×1 + 高级CPU×1 + 高级GPU×1 + 原内存条×6 + 原硬盘×1
//        + 原电源机箱×1 + 718 合金板×4 + 精英高端机械臂×2
//   ⑤ 高级航天集成电脑：高级机箱×1 + 原屏幕×1 + 原键盘×1 + 精英电路芯片×2
//        + 718 合金板×2 + 718 合金环×2 + 焊锡瓶×1
//   ⑥ 航天科研控与计算集成电脑（2026-12-27 用户定）：类型同高级机箱（ltxi:fabricating）；
//       以高级机箱为底：高级主板 2（原1）、原内存条 2（原6）、去掉精英机械臂 2，
//       加入精英高端传感器×1 + 精英高端发射器×1；CPU/GPU/硬盘/电源机箱/718 合金板×4 不变。
//       电路号：由 LTXCircuitAssignments 固定为「高级机箱电路号 + 1」。
//
//   电路号：ltxi:fabricating 由 LTXCircuitAssignments 按“抢料冲突图”自动着色分配；
//   五条新配方材料池各不相同、且与旧电脑 6 件套（ltxi:assembling 桥接进 fabricating）不重料，
//   不会互相顶号。能量沿用 548×ticks×复杂度 + 焊锡mB×200。
// ============================================================
ServerEvents.recipes(event => {
	var GROUP = 'elite_chip_auto'
	var CHIP = 'unbound:elite_chip_core'
	var T3 = 'ltxi:t3_circuit' // 精英电路芯片（不用精英集成电路）
	var TRANS = 'kubejs:transistor'
	var CAP = 'kubejs:capacitor'
	var DIE = 'kubejs:chip_die'
	var P718 = 'kubejs:alloy_718_plate'
	var R718 = 'kubejs:alloy_718_ring'
	var BOLT = 'kubejs:silver_bolt'
	var TUBE = 'unbound:copper_tube'
	var SOLDER = 'kubejs:solder_bottle'
	var E_SENSOR = 'new_horizoncore:elite_sensor'
	var E_EMITTER = 'new_horizoncore:elite_emitter'
	var E_MOTOR = 'new_horizoncore:elite_motor'
	var E_ARM = 'new_horizoncore:elite_robot_arm'

	// [配方id, 产物, 时长t, [[物品,数量]...]]
	var RECIPES = [
		// 主板（参考旧主板 600t：电路2 + 集成电路4 + 晶体管8 + 电容12 + 环氧板3 + 银螺栓6）
		['kubejs:fabricating/advanced_computer_motherboard', 'new_horizoncore:advanced_computer_motherboard', 700, [
			[CHIP, 2], [T3, 4], [TRANS, 8], [CAP, 12], [P718, 3], [BOLT, 6], [E_SENSOR, 2], [SOLDER, 2]
		]],
		// CPU（参考旧 CPU 600t：电路2 + 集成电路2 + 晶体管16 + 电容4 + 裸片4 + 均热板1）
		['kubejs:fabricating/advanced_computer_cpu', 'new_horizoncore:advanced_computer_cpu', 600, [
			[CHIP, 4], [T3, 2], [TRANS, 16], [CAP, 8], [DIE, 4], [P718, 2], [SOLDER, 1]
		]],
		// GPU（参考旧 GPU 800t：电路2 + 集成电路3 + 晶体管12 + 电容8 + 均热板2 + 铜管4）
		['kubejs:fabricating/advanced_computer_gpu', 'new_horizoncore:advanced_computer_gpu', 800, [
			[CHIP, 2], [T3, 3], [TRANS, 12], [CAP, 8], [P718, 4], [TUBE, 4], [E_MOTOR, 2]
		]],
		// 机箱（参考旧机箱：6 件套直装；内存条/硬盘/电源没另做高级版，继续用原物品）
		['kubejs:fabricating/advanced_computer_chassis', 'new_horizoncore:advanced_computer_chassis', 500, [
			['new_horizoncore:advanced_computer_motherboard', 1],
			['new_horizoncore:advanced_computer_cpu', 1],
			['new_horizoncore:advanced_computer_gpu', 1],
			['kubejs:computer_ram', 6],
			['kubejs:computer_hard_drive', 1],
			['kubejs:computer_psu_case', 1],
			[P718, 4], [E_ARM, 2]
		]],
		// 整机（参考旧整机 400t：机箱 + 屏幕 + 键盘；屏幕/键盘没另做高级版，继续用原物品）
		['kubejs:fabricating/advanced_space_integrated_computer', 'new_horizoncore:advanced_space_integrated_computer', 500, [
			['new_horizoncore:advanced_computer_chassis', 1],
			['kubejs:computer_screen', 1],
			['kubejs:computer_keyboard', 1],
			[T3, 2], [P718, 2], [R718, 2], [SOLDER, 1]
		]],
		// 航天科研控与计算集成电脑（2026-12-27 用户定，机箱改版：无机械臂，+传感器/发射器）
		['kubejs:fabricating/space_research_computer', 'new_horizoncore:space_research_computer', 600, [
			['new_horizoncore:advanced_computer_motherboard', 2],
			['new_horizoncore:advanced_computer_cpu', 1],
			['new_horizoncore:advanced_computer_gpu', 1],
			['kubejs:computer_ram', 2],
			['kubejs:computer_hard_drive', 1],
			['kubejs:computer_psu_case', 1],
			[P718, 4], [E_SENSOR, 1], [E_EMITTER, 1]
		]]
	]

	// 能量公式与精英自动装配机桥一致：548×ticks×（1+0.08×(种类-1)+0.02×(总数-种类)）+ 焊锡mB×200
	function energyOf(time, mats) {
		var kinds = mats.length
		var total = 0
		var solderMb = 0
		mats.forEach(function (m) {
			total += m[1]
			if (m[0] === SOLDER) solderMb += m[1] * 10
		})
		var factor = 1 + 0.08 * (kinds - 1) + 0.02 * (total - kinds)
		return Math.round(548 * time * factor + solderMb * 200)
	}

	var n = 0
	var failed = []
	RECIPES.forEach(function (r) {
		// Rhino：回调里统一 var（const/let 循环内会 redeclaration）
		var id = r[0], out = r[1], time = r[2], mats = r[3]
		try {
			var energy = energyOf(time, mats)
			var ings = mats.map(function (m) { return { item: m[0], count: m[1] } })
			event.custom({
				type: 'ltxi:fabricating',
				group: GROUP,
				energy_required: energy,
				ingredients: ings,
				result: { count: 1, id: out }
			}).id(id)
			n++
			console.info('[高级航天电脑] ' + out + ' ← 精英自动装配机 ' + energy + ' FE / ' + time + 't / ' + mats.length + ' 种料')
		} catch (e) {
			failed.push(out + ' :: ' + e)
		}
	})
	console.info('[高级航天电脑] 6 件配方（含航天科研控与计算集成电脑）→ ltxi:fabricating 精英自动装配机：成功 ' + n + '/' + RECIPES.length + ' 条')
	if (failed.length > 0) console.error('[高级航天电脑] 配方失败：' + failed.join(' | '))
})
