// ============================================================
// 火箭燃料涡轮发电机 运行配方（server，/reload 生效）
//
//   机器：new_horizoncore:rocket_fuel_turbine_generator（MBD2 HV 多方块）
//   配方类型：new_horizoncore:rocket_fuel_turbine_generator
//
//   额定输出：2048 FE/t（恒定，每 tick 输出）
//   燃料（两种火箭燃料）：
//     · 煤油 RP-1   unbound:rocket_fuel
//     · 氢氧燃料    kubejs:hydrolox
//   氧化剂 / 辅助燃烧（二选一）：
//     · 氧气        #c:oxygen（mekanism:oxygen / ltxi:oxygen）
//     · 烟气        kubejs:flue_gas —— 辅助燃烧，燃料利用率更高（每 tick 更少燃料）
//
//   输入全部 perTick：每 tick 校验并扣除，缺任一即停机（不会空转）。
//   ★ 需要主控内装入「镍铌基塔合金转子」才会运行（Java 侧拦截，无转子直接不启动）。
// ============================================================

const RFT_TYPE = 'new_horizoncore:rocket_fuel_turbine_generator'
const RFT_DURATION = 1200           // 1 分钟一个周期（仅进度条用；发电/耗料逐 tick 结算）
const RFT_FE = 2048                 // 恒定发电功率 FE/t

ServerEvents.recipes(event => {
	event.remove({ type: RFT_TYPE })

	// [代号, 燃料 id, 氧气版燃料用量 mB/t, 氧气用量 mB/t, 烟气版燃料用量 mB/t, 烟气用量 mB/t]
	// 烟气版燃料用量比氧气版少 1/3 → 同样 2048 FE/t 更省燃料（燃料利用率更高）
	const FUELS = [
		['kerosene', 'unbound:rocket_fuel', 6, 6, 4, 5],
		['hydrolox', 'kubejs:hydrolox',     3, 4, 2, 3]
	]

	const fin = content => ({ content, perTick: true })
	const feOut = () => [{ content: RFT_FE, perTick: true }]

	FUELS.forEach(f => {
		const [name, fuelId, fuelO2, o2Amt, fuelFlue, flueAmt] = f

		// ① 燃料 + 氧气
		event.custom({
			type: RFT_TYPE,
			duration: RFT_DURATION,
			priority: 0,
			inputs: { fluid: [
				fin({ fluid: fuelId, amount: fuelO2 }),
				fin({ tag: 'c:oxygen', amount: o2Amt })
			] },
			outputs: { forge_energy: feOut() }
		}).id('kubejs:rocket_fuel_turbine/' + name + '_oxygen')

		// ② 燃料 + 烟气（辅助燃烧：更省燃料）
		event.custom({
			type: RFT_TYPE,
			duration: RFT_DURATION,
			priority: 1,
			inputs: { fluid: [
				fin({ fluid: fuelId, amount: fuelFlue }),
				fin({ fluid: 'kubejs:flue_gas', amount: flueAmt })
			] },
			outputs: { forge_energy: feOut() }
		}).id('kubejs:rocket_fuel_turbine/' + name + '_flue')
	})

	console.info('[火箭燃料涡轮发电机] 4 条配方已注册（煤油/氢氧 × 氧气/烟气），恒定 2048 FE/t，烟气版省 1/3 燃料')
})
