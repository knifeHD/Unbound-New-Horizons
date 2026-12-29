// ============================================================
// 氢氧燃料（Hydrolox）流体注册（startup，2026-12-22 用户定稿）
//   真实资料：液氢（LH2，沸点约 20 K / -253 ℃）+ 液氧（LOX，沸点约 90 K / -183 ℃），
//   真空比冲 440~465 s（煤油/液氧约 310~360 s），燃烧产物主要是水蒸气；常用混合比约 5.5~6:1（LOX:LH2 质量）。
//   游戏化：kubejs:hydrolox，由「高级电解分离器（MV 高级机器）」制氢氧 +「化学反应釜」合成；
//   给两款火箭加注后，太空段真空比冲 ×1.30（续航/Δv +30%）。
// ============================================================
StartupEvents.registry('fluid', event => {
	event.create('hydrolox')
		.tint(0xBFE9FF)
		.stillTexture('kubejs:fluid/reagent_still')
		.flowingTexture('kubejs:fluid/reagent_flowing')
		.translucent()
		.displayName('氢氧燃料')
		.type(t => t
			.density(360)          // 液氢/液氧混合平均密度量级 kg/m³
			.viscosity(110)        // 低粘低温液体
			.temperature(20)       // 深冷（以液氢沸点 20 K 标定）
			.canConvertToSource(false)
			.canExtinguish(false)  // 不灭火（助燃）
			.canDrown(true)
			.canSwim(true)
		)
		.slopeFindDistance(4)
		.levelDecreasePerBlock(1)
		.tickRate(5)
})
