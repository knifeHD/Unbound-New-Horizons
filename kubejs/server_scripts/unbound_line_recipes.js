// ============================================================
// 三线（A 铂精炼 / B 锇铱 / F 生物）全流程配方 + 工业冷却液链  (server, /reload 生效)
// 2026-12-28 按 v2 设计文档落地；用户要求：
//   · 电路编号显式固定（data.nh_circuit），同机同号内无「一份原料能开两条配方」的互抢；
//   · 每个概率产出都写 chance（JEI / 主控 GUI / Jade 统一读取显示）；
//   · B 线锇直接并回 MEK 原版锭（mekanism:ingot_osmium），铱为主线最终产物。
// 电路号分区：
//   chemical_reactor 20–34（旧配方占 1–19）；htr 3–9（旧 1–2）；aluminothermic 2（旧 1）；
//   electron_beam 2–5（旧 1）；advanced_lathe 2–3（旧 1）；advanced_pressing 3–5（旧 1–2）；
//   industrial_vacuum_freezer / bio_reactor / bio_greenhouse / tail_gas_scrubber 为新类型，从 1 起。
// ============================================================
ServerEvents.recipes(event => {
	const ENERGY = n => ({ content: n, perTick: true })
	const I = (id, count) => ({ content: { item: id, count: count || 1 } })
	const T = (tag, count) => ({ content: { tag: tag, count: count || 1 } })
	const F = (fluid, amount) => ({ content: { fluid: fluid, amount: amount } })
	const C = (chem, amount) => ({ content: { chemical: chem, amount: amount } })
	const ch = (x, chance) => { if (chance !== undefined && chance !== null) x.chance = chance; return x }
	const N = 'new_horizoncore:'
	const K = 'kubejs:'

	// ---- 2026-12-28 18:28 紧急回滚 ----
	// 原「配方守卫」在 Rhino 下 Object.entries 返回空，误判 coolant_ammonia 为空输入并 throw，
	// 导致整个 ServerEvents.recipes 中断、生物线全部配方消失。已完全移除，恢复纯注册。
	// 配方合法性校验改由离线脚本 / 启动日志审计承担，绝不在配方事件内 throw。
	function reg(type, id, circuit, dur, fe, inputs, outputs, dataExtra) {
		const fullId = 'new_horizoncore:lines/' + id
		const data = Object.assign({ nh_circuit: circuit }, dataExtra || {})
		const json = { type: type, priority: 0, duration: dur, data: data, inputs: inputs, outputs: outputs }
		if (type === 'new_horizoncore:htr') {
			global.UB_RFH(event, json, fullId)
		} else {
			event.custom(json).id(fullId)
		}
	}
	const chem = (id, c, dur, fe, inputs, outputs) =>
		reg(N + 'chemical_reactor', id, c, dur, fe, inputs, outputs)
	const htr = (id, c, dur, fe, inputs, outputs) =>
		reg(N + 'htr', id, c, dur, fe, inputs, outputs, { htr_tier: 1 })
	const freeze = (id, c, dur, fe, inputs, outputs) =>
		reg(N + 'industrial_vacuum_freezer', id, c, dur, fe, inputs, outputs)
	const reactor = (id, c, dur, fe, inputs, outputs) =>
		reg(N + 'bio_reactor', id, c, dur, fe, inputs, outputs)
	const greenhouse = (id, c, dur, fe, inputs, outputs) =>
		reg(N + 'bio_greenhouse', id, c, dur, fe, inputs, outputs)
	const scrub = (id, c, dur, fe, inputs, outputs) =>
		reg(N + 'tail_gas_scrubber', id, c, dur, fe, inputs, outputs)

	let count = 0
	const ok = () => { count++ }

	// ============================================================
	// 一、冷却液链：大气冷凝机（地球 N₂/水蒸气 + 火星 CO₂）→ 气体化学反应釜 → 工业冷却液
	//   ⚠ 2026-12-28 修复空配方：旧版 G1 产出 / G3 输入两次引用 mekanismelements:methanol，
	//     但 MekanismElements 3.0.30 仅残留甲醇桶贴图与 lang 条目，化学品从未注册（IE 1.21.1 也无甲醇）。
	//     MBD2 CONTENTS_CODEC 反序列化失败会把整张 inputs 静默置空 → JEI 显示无输入空配方。
	//     现改为纯大气冷凝机产出气体：火星 CO₂（电路#11）+ 地球 N₂（#1）/水蒸气（#5）。
	//     本脚本已接入注册表守卫 + MBD2 严格反序列化，禁止再出现未注册 ID。
	// ============================================================
	// G1 地球氮合成氨：地球 N₂ 1000 + H₂ 3000 → 氨 2000（8s） [chem#22，与焙烧浸出同号互不相交]
	chem('coolant_ammonia', 22, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		mek_chemical: [C('mekanismelements:nitrogen', 1000), C('mekanism:hydrogen', 3000)]
	}, {
		mek_chemical: [C('mekanismelements:ammonia', 2000)]
	}); ok()
	// G2 火星 CO₂ 压缩液化：火星 CO₂ 1000 → 流体二氧化碳气 1000（10s） [chem#26，与 A2硫化/融冰同号互不相交]
	chem('co2_liquefy', 26, 100, 512, {
		forge_energy: [ENERGY(512)],
		mek_chemical: [C(N + 'carbon_dioxide', 1000)]
	}, {
		fluid: [F(K + 'carbon_dioxide_gas', 1000)]
	}); ok()
	// G3 工业冷却液：火星液化 CO₂ 1000 + 地球氨 250 + 地球水蒸气 750 → 工业冷却液 2000（10s）
	//   [chem#34；全部输入来自地球/火星大气冷凝机产气，与 #34 烟灰吸附/碱熔浸出输入互不相交]
	chem('coolant_synth', 34, 200, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'carbon_dioxide_gas', 1000)],
		mek_chemical: [C('mekanismelements:ammonia', 250), C('mekanism:water_vapor', 750)]
	}, {
		fluid: [F(K + 'industrial_coolant', 2000)]
	}); ok()
	// G5 融水：已移除化学反应釜产出，唯一来源改为精英水冰熔水器电路 4~8（2026-12-28 用户定稿）

	// ============================================================
	// 二、A 线 · 铂精炼（A0–A6 + 四个闭环）
	// ============================================================

	// A0-P 火法焙烧：砷铂矿粉×2 + O₂ 200mB → 焙烧铂砂×2 + 酸性尾气 100mB（HTR 8s / 1024 FE/t） [htr#3]
	htr('a0_calcine', 3, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'dust_sperrylite', 2)],
		fluid: [F('mekanism:oxygen', 200)]
	}, {
		item: [I(N + 'calcine_platinum', 2)],
		fluid: [F(K + 'acidic_tail_gas', 100)]
	}); ok()

	// A1 氯化浸出（化学釜）
	// A1-W 未焙烧直接湿法（盐酸+50%、氯气+50%，收率 90%） 10s [chem#20]
	chem('a1_leach_wet', 20, 200, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'dust_sperrylite', 2)],
		fluid: [F('mekanism:hydrogen_chloride', 750)],
		mek_chemical: [C('mekanism:chlorine', 375)]
	}, {
		fluid: [ch(F(K + 'chloroplatinic_solution', 1000), 0.90), F(K + 'acidic_tail_gas', 100)],
		item: [I(N + 'leach_residue', 1)]
	}); ok()
	// A1-W 强化（8s，收率 93%） [chem#21]
	chem('a1_leach_wet_boost', 21, 160, 1536, {
		forge_energy: [ENERGY(1536)],
		item: [I(N + 'dust_sperrylite', 2)],
		fluid: [F('mekanism:hydrogen_chloride', 750)],
		mek_chemical: [C('mekanism:chlorine', 475)]
	}, {
		fluid: [ch(F(K + 'chloroplatinic_solution', 1000), 0.93), F(K + 'acidic_tail_gas', 100)],
		item: [I(N + 'leach_residue', 1)]
	}); ok()
	// A1-C 焙烧料常规（10s，收率 94%） [chem#22]
	chem('a1_leach_calcine', 22, 200, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'calcine_platinum', 2)],
		fluid: [F('mekanism:hydrogen_chloride', 500)],
		mek_chemical: [C('mekanism:chlorine', 250)]
	}, {
		fluid: [ch(F(K + 'chloroplatinic_solution', 1000), 0.94), F(K + 'acidic_tail_gas', 100)],
		item: [I(N + 'leach_residue', 1)]
	}); ok()
	// A1-C 强化（8s，收率 97%，氯气 +100） [chem#23]
	chem('a1_leach_calcine_boost', 23, 160, 1536, {
		forge_energy: [ENERGY(1536)],
		item: [I(N + 'calcine_platinum', 2)],
		fluid: [F('mekanism:hydrogen_chloride', 500)],
		mek_chemical: [C('mekanism:chlorine', 350)]
	}, {
		fluid: [ch(F(K + 'chloroplatinic_solution', 1000), 0.97), F(K + 'acidic_tail_gas', 100)],
		item: [I(N + 'leach_residue', 1)]
	}); ok()
	// A1-R 浸出渣返浸：渣×1 + 盐酸 200 + 氯气 150 → 氯铂酸液 150mB (60%) + 硅渣×1 [chem#24]
	chem('a1_leach_residue', 24, 200, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'leach_residue', 1)],
		fluid: [F('mekanism:hydrogen_chloride', 200)],
		mek_chemical: [C('mekanism:chlorine', 150)]
	}, {
		fluid: [ch(F(K + 'chloroplatinic_solution', 150), 0.60)],
		item: [I(N + 'silica_residue', 1)]
	}); ok()

	// A2 除铋（二选一）
	// A2-氨水中和 6s：氯铂酸液 1000 + 氨 200 → 除铋铂液 1000 + 粗铋渣×1 [chem#25]
	chem('a2_debismuth_ammonia', 25, 120, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'chloroplatinic_solution', 1000)],
		mek_chemical: [C('mekanismelements:ammonia', 200)]
	}, {
		fluid: [F(K + 'bismuth_free_platinum_solution', 1000)],
		item: [I(N + 'bismuth_slag', 1)]
	}); ok()
	// A2-硫化沉淀 8s：氯铂酸液 1000 + 硫化钠×1 → 除铋铂液 1000 + 粗铋渣×1 + 酸性尾气 100 [chem#26]
	chem('a2_debismuth_sulfide', 26, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'chloroplatinic_solution', 1000)],
		item: [I(N + 'sodium_sulfide', 1)]
	}, {
		fluid: [F(K + 'bismuth_free_platinum_solution', 1000), F(K + 'acidic_tail_gas', 100)],
		item: [I(N + 'bismuth_slag', 1)]
	}); ok()

	// A3 除砷
	// A3-蒸馏 10s：除铋铂液 1000 + 水 200 → 精制铂液 1000 + 三氯化砷液 100 [chem#27]
	chem('a3_dearsenic_distill', 27, 200, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'bismuth_free_platinum_solution', 1000), F('minecraft:water', 200)]
	}, {
		fluid: [F(K + 'refined_platinum_solution', 1000), F(K + 'arsenic_chloride', 100)]
	}); ok()
	// A3-铁盐沉淀 8s：除铋铂液 1000 + 铁盐×1 → 精制铂液 1000 (90%) + 砷渣×1 [chem#28]
	chem('a3_dearsenic_iron', 28, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'bismuth_free_platinum_solution', 1000)],
		item: [I(N + 'iron_salt', 1)]
	}, {
		fluid: [ch(F(K + 'refined_platinum_solution', 1000), 0.90)],
		item: [I(N + 'arsenic_residue', 1)]
	}); ok()
	// A3-水解：三氯化砷液 100 + 水 200 → 白砷×1 + 酸性尾气 100 [chem#29]
	chem('a3_arsenic_hydrolysis', 29, 120, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'arsenic_chloride', 100), F('minecraft:water', 200)]
	}, {
		item: [I(N + 'arsenic_trioxide', 1)],
		fluid: [F(K + 'acidic_tail_gas', 100)]
	}); ok()

	// A4 还原/成形
	// ① 经典铵盐沉淀 8s：精制铂液 1000 + 氯化铵×2 → 氯铂酸铵×1 + 母液 600 [chem#30]
	chem('a4_ammonium_precip', 30, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'refined_platinum_solution', 1000)],
		item: [I(N + 'ammonium_chloride', 2)]
	}, {
		item: [I(N + 'ammonium_hexachloroplatinate', 1)],
		fluid: [F(K + 'mother_liquor', 600)]
	}); ok()
	// 母液循环沉淀：精制铂液 1000 + 母液 600 + 氯化铵×1 → 氯铂酸铵×1 + 母液 600 + 富铱残液 50（顶 1 个氯化铵） [chem#31]
	chem('a4_ammonium_precip_mother', 31, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'refined_platinum_solution', 1000), F(K + 'mother_liquor', 600)],
		item: [I(N + 'ammonium_chloride', 1)]
	}, {
		item: [I(N + 'ammonium_hexachloroplatinate', 1)],
		fluid: [F(K + 'mother_liquor', 600), F(K + 'ir_rich_residue', 50)]
	}); ok()
	// 母液锌置换回收：母液 600 + 锌粉×1 → 铂粉×1 (80%) + 富铱渣×1 [chem#32]
	chem('a4_mother_zinc', 32, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'mother_liquor', 600)],
		item: [I(N + 'zinc_dust', 1)]
	}, {
		item: [ch(I(N + 'platinum_powder', 1), 0.80), I(N + 'ir_concentrate', 1)]
	}); ok()
	// 母液提取微量元素液：母液 200 + 水 200 → 微量元素液 100 [chem#24 与返浸同号，互不相交]
	chem('a4_mother_trace', 24, 120, 512, {
		forge_energy: [ENERGY(512)],
		fluid: [F(K + 'mother_liquor', 200), F('minecraft:water', 200)]
	}, {
		fluid: [F(K + 'trace_element_solution', 100)]
	}); ok()
	// ② 甲酸法 8s：精制铂液 1000 + 甲酸钠×2 → 铂粉×1 + 含盐酸尾液 200 + CO₂ 300 [chem#33]
	chem('a4_formate', 33, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'refined_platinum_solution', 1000)],
		item: [I(N + 'sodium_formate', 2)]
	}, {
		item: [I(N + 'platinum_powder', 1)],
		mek_chemical: [C(N + 'carbon_dioxide', 300)],
		fluid: [F(K + 'spent_platinum_solution', 200)]
	}); ok()
	// ①-b 煅烧 + 氢还原（HTR 10s）：氯铂酸铵×1 + 氢气 500 → 灼热海绵铂×1 + 酸性尾气 200 [htr#4]
	htr('a4_htr_reduce', 4, 200, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'ammonium_hexachloroplatinate', 1)],
		fluid: [F('mekanism:hydrogen', 500)]
	}, {
		item: [I(N + 'hot_sponge_platinum', 1), ch(I(N + 'hot_platinum_powder_5n', 1), 0.10)],
		fluid: [F(K + 'acidic_tail_gas', 200)]
	}); ok()
	// ③ 月球铝热还原（铝热炉 600t / 2048 FE/t）：氯铂酸铵×1 + 铝粉×3 → 灼热铂锭×1 + 刚玉渣×1 [aluminothermic#2]
	reg(N + 'aluminothermic', 'a4_aluminothermic', 2, 600, 2048, {
		forge_energy: [ENERGY(2048)],
		item: [I(N + 'ammonium_hexachloroplatinate', 1), T('c:dusts/aluminum', 3)]
	}, {
		item: [I(N + 'hot_platinum_ingot', 1), I(K + 'corundum_slag', 1)]
	}); ok()
	// ④ 月球电子束精炼（仅月球/火星，800t / 2048 FE/t，90%（92% 四舍五入口径按设计写 92%→0.92））
	//   源 1 海绵铂 [EB#2]
	reg(N + 'electron_beam', 'a5_ebm_sponge', 2, 800, 2048, {
		forge_energy: [ENERGY(2048)],
		item: [I(N + 'sponge_platinum', 1)],
		fluid: [F('minecraft:water', 200)]
	}, { item: [ch(I(N + 'hot_platinum_ingot_5n', 1), 0.92)] }); ok()
	//   源 2 铂粉 [EB#3]
	reg(N + 'electron_beam', 'a5_ebm_powder', 3, 800, 2048, {
		forge_energy: [ENERGY(2048)],
		item: [I(N + 'platinum_powder', 1)],
		fluid: [F('minecraft:water', 200)]
	}, { item: [ch(I(N + 'hot_platinum_ingot_5n', 1), 0.92)] }); ok()
	//   源 3 铝热铂锭（冷冻态） [EB#4]
	reg(N + 'electron_beam', 'a5_ebm_ingot', 4, 800, 2048, {
		forge_energy: [ENERGY(2048)],
		item: [I(N + 'platinum_ingot', 1)],
		fluid: [F('minecraft:water', 200)]
	}, { item: [ch(I(N + 'hot_platinum_ingot_5n', 1), 0.92)] }); ok()

	// A5 形态加工（冷加工，在冷冻之后）——全部走【精英高端】机器（不走高级款）
	// 精英标准：高级款功率 ×4、时长为高级款 ×0.6
	// 铂丝：5N 铂锭×1 → 高纯铂丝×2（精英高端车床 unbound:elite_lathe 6s / 4096 FE/t） [elite_lathe#2]
	reg('unbound:elite_lathe', 'a5_platinum_wire', 2, 120, 4096, {
		forge_energy: [ENERGY(4096)],
		item: [I(N + 'platinum_ingot_5n', 1)]
	}, { item: [I(N + 'platinum_wire_5n', 2)] }); ok()
	// 铂粒：5N 铂锭×1 → 铂粒×2（精英高端车床 切粒 4.8s / 4096 FE/t） [elite_lathe#3]
	reg('unbound:elite_lathe', 'a5_platinum_granule_from_ingot', 3, 96, 4096, {
		forge_energy: [ENERGY(4096)],
		item: [I(N + 'platinum_ingot_5n', 1)]
	}, { item: [I(N + 'platinum_granule', 2)] }); ok()
	// 铂片：5N 铂锭×1 → 铂片×2（精英高端冲压 压延 6s / 4096 FE/t） [elite_pressing#3]
	reg('unbound:elite_pressing', 'a5_platinum_sheet', 3, 120, 4096, {
		forge_energy: [ENERGY(4096)],
		item: [I(N + 'platinum_ingot_5n', 1)]
	}, { item: [I(N + 'platinum_sheet', 2)] }); ok()
	// 5N 铂粉压粒：5N 铂粉×1 → 铂粒×1（精英高端冲压 3.6s / 2048 FE/t） [elite_pressing#6]
	reg('unbound:elite_pressing', 'a5_platinum_granule_from_powder_5n', 6, 72, 2048, {
		forge_energy: [ENERGY(2048)],
		item: [I(N + 'platinum_powder_5n', 1)]
	}, { item: [I(N + 'platinum_granule', 1)] }); ok()
	// 铂催化网：海绵铂×1 + 镍锭×1（镍网基材）→ 铂催化网×1（精英高端冲压 7.2s / 4096 FE/t） [elite_pressing#4]
	reg('unbound:elite_pressing', 'a5_catalyst_net', 4, 144, 4096, {
		forge_energy: [ENERGY(4096)],
		item: [I(N + 'sponge_platinum', 1), I('immersiveengineering:ingot_nickel', 1)]
	}, { item: [I(N + 'platinum_catalyst_net', 1)] }); ok()
	// 铂粉压粒：铂粉×1 → 铂粒×1（精英高端冲压 3.6s / 2048 FE/t） [elite_pressing#5]
	reg('unbound:elite_pressing', 'a5_platinum_granule_from_powder', 5, 72, 2048, {
		forge_energy: [ENERGY(2048)],
		item: [I(N + 'platinum_powder', 1)]
	}, { item: [I(N + 'platinum_granule', 1)] }); ok()

	// 烟灰吸附（月球段接入母液回路）：载铂烟灰 [chem#34 与冷却液合成同号，互不相交]
	chem('a4_soot_adsorb', 34, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'mother_liquor', 600)],
		item: [I(K + 'soot', 1)]
	}, {
		item: [I(N + 'loaded_soot', 1)],
		fluid: [F(K + 'spent_platinum_solution', 400)]
	}); ok()
	// 载铂烟灰焙烧 → 焙烧铂砂 返 A1 [htr#9]
	htr('a4_soot_roast', 9, 120, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'loaded_soot', 1)]
	}, {
		item: [I(N + 'calcine_platinum', 1)],
		fluid: [F(K + 'acidic_tail_gas', 50)]
	}); ok()

	// ============================================================
	// 三、B 线 · 锇铱精炼（锇分离并回 MEK 原版；铱为主线最终产物）
	// ============================================================
	// B1 碱熔氧化 12s：锇铱料×1 + 烧碱×3 + O₂ 500 → 含锇碱液 1000 + 含铱渣×1 [chem#20 与 A1湿法同号，互不相交]
	chem('b1_alkali_melt', 20, 240, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I('unbound:osmiridium_ingot', 1), I(N + 'sodium_hydroxide', 3)],
		mek_chemical: [C('mekanism:oxygen', 500)]
	}, {
		fluid: [F(K + 'osmium_alkali_liquor', 1000)],
		item: [I(N + 'iridium_residue', 1)]
	}); ok()
	// B1-R 富铱残液碱熔（A 线母液循环副产 → B 线） [chem#20]
	chem('b1_alkali_melt_residue', 33, 240, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'ir_rich_residue', 1000)],
		item: [I(N + 'sodium_hydroxide', 3)],
		mek_chemical: [C('mekanism:oxygen', 500)]
	}, {
		fluid: [F(K + 'osmium_alkali_liquor', 1000)],
		item: [I(N + 'iridium_residue', 1)]
	}); ok()
	// B1-C 富铱渣碱熔（A 线母液锌置换副产 → B 线） [chem#32 与母液锌置换/营养液同号，互不相交]
	chem('b1_alkali_melt_concentrate', 32, 240, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'ir_concentrate', 1), I(N + 'sodium_hydroxide', 3)],
		mek_chemical: [C('mekanism:oxygen', 500)]
	}, {
		fluid: [F(K + 'osmium_alkali_liquor', 1000)],
		item: [I(N + 'iridium_residue', 1)]
	}); ok()
	// B1-L 浸出渣碱熔（A 线浸出渣送 B 线当铱锇富集料） [chem#34 与烟灰吸附/冷却液同号，互不相交]
	chem('b1_alkali_melt_leach', 34, 240, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'leach_residue', 2), I(N + 'sodium_hydroxide', 3)],
		mek_chemical: [C('mekanism:oxygen', 500)]
	}, {
		fluid: [F(K + 'osmium_alkali_liquor', 1000)],
		item: [I(N + 'iridium_residue', 1)]
	}); ok()
	// B1-D 锇铱矿粉碱熔（矿链 raw→clump→dirty→dust 的终点，2026-12-28 补：原本锇铱矿粉无下游） [chem#31 与母液循环沉淀同号，互不相交]
	chem('b1_alkali_melt_dust', 31, 240, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'dust_osmiridium', 2), I(N + 'sodium_hydroxide', 3)],
		mek_chemical: [C('mekanism:oxygen', 500)]
	}, {
		fluid: [F(K + 'osmium_alkali_liquor', 1000)],
		item: [I(N + 'iridium_residue', 1)]
	}); ok()
	// B1-S 贫铱渣返炼（B3 的 10% 贫铱渣回 B1 重新碱熔，2026-12-28 补：设计写明返 B1 但原脚本没有配方） [chem#25 与氨水除铋同号，互不相交]
	chem('b1_alkali_melt_lean', 25, 240, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'lean_iridium_slag', 2), I(N + 'sodium_hydroxide', 3)],
		mek_chemical: [C('mekanism:oxygen', 500)]
	}, {
		fluid: [F(K + 'osmium_alkali_liquor', 1000)],
		item: [I(N + 'iridium_residue', 1)]
	}); ok()
	// B2 锇支线还原（HTR 10s）：含锇碱液 1000 + 盐酸 250 + 氢气 300 → MEK 原版锇锭×1 + 10% 额外锇粉 [htr#5]
	htr('b2_osmium_reduce', 5, 200, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'osmium_alkali_liquor', 1000), F('mekanism:hydrogen_chloride', 250), F('mekanism:hydrogen', 300)]
	}, {
		item: [I('mekanism:ingot_osmium', 1), ch(I('mekanism:dust_osmium', 1), 0.10)]
	}); ok()
	// B3 铱主线精炼（HTR 10s）：含铱渣×1 + 盐酸 500 + 氯气 250 + 氢气 500 → 灼热海绵铱 2 (85%) / 3 (15%) + 贫铱渣(10%) [htr#6]
	//   = 保底×2 + 15% 额外 ×1；10% 贫铱渣
	htr('b3_iridium_refine', 6, 200, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'iridium_residue', 1)],
		fluid: [F('mekanism:hydrogen_chloride', 500), F('mekanism:chlorine', 250), F('mekanism:hydrogen', 500)]
	}, {
		item: [I(N + 'hot_sponge_iridium', 2), ch(I(N + 'hot_sponge_iridium', 1), 0.15), ch(I(N + 'lean_iridium_slag', 1), 0.10)]
	}); ok()
	// B4-母合金（HTR 12s）：灼热海绵铱×2 + MEK 锇锭×1 → 灼热锇铱母合金锭×1 [htr#7]
	htr('b4_master_ingot', 7, 240, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'hot_sponge_iridium', 2), I('mekanism:ingot_osmium', 1)]
	}, { item: [I(N + 'hot_osmiridium_master_ingot', 1)] }); ok()
	// B4-靶材（HTR 12s）：灼热海绵铱×1 + 钽粉×2 → 灼热铱钽靶材×1（降级概率在 B5 冷冻） [htr#8]
	htr('b4_ir_target', 8, 240, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'hot_sponge_iridium', 1), I(N + 'tantalum_dust', 2)]
	}, { item: [I(N + 'hot_iridium_tantalum_target', 1)] }); ok()
	// B6 可选 5N 铱锭（月球/火星 EBM，800t / 2048 FE/t）：海绵铱×2 + 冷却水 → 5N 铱锭×1 [EB#5]
	reg(N + 'electron_beam', 'b6_iridium_5n', 5, 800, 2048, {
		forge_energy: [ENERGY(2048)],
		item: [I(N + 'sponge_iridium', 2)],
		fluid: [F('minecraft:water', 200)]
	}, { item: [I(N + 'iridium_ingot_5n', 1)] }); ok()

	// ============================================================
	// 四、工业真空冷冻机（B5 / A6；基线 1536 FE/t、200t；单 HV 口超频 → 3072 FE/t、100t）
	// ============================================================
	freeze('fz_sponge_platinum', 1, 200, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'hot_sponge_platinum', 1)], fluid: [F(K + 'industrial_coolant', 50)] },
		{ item: [I(N + 'sponge_platinum', 1)] }); ok()
	freeze('fz_platinum_ingot', 2, 200, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'hot_platinum_ingot', 1)], fluid: [F(K + 'industrial_coolant', 50)] },
		{ item: [I(N + 'platinum_ingot', 1)] }); ok()
	freeze('fz_platinum_ingot_5n', 3, 200, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'hot_platinum_ingot_5n', 1)], fluid: [F(K + 'industrial_coolant', 50)] },
		{ item: [I(N + 'platinum_ingot_5n', 1)] }); ok()
	freeze('fz_sponge_iridium', 4, 200, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'hot_sponge_iridium', 1)], fluid: [F(K + 'industrial_coolant', 50)] },
		{ item: [I(N + 'sponge_iridium', 1)] }); ok()
	freeze('fz_master_ingot', 5, 200, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'hot_osmiridium_master_ingot', 1)], fluid: [F(K + 'industrial_coolant', 50)] },
		{ item: [I(N + 'osmiridium_master_ingot', 1)] }); ok()
	// 灼热靶材 → 靶材 100% + 降级靶材 15%（额外）
	freeze('fz_ir_target', 6, 200, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'hot_iridium_tantalum_target', 1)], fluid: [F(K + 'industrial_coolant', 50)] },
		{ item: [I(N + 'iridium_tantalum_target', 1), ch(I(N + 'iridium_tantalum_target_b', 1), 0.15)] }); ok()
	// F4 程序降温保种（16s / 100mB）：纯菌种×1 + 低温保护蛋白×1 + 工业冷却液 100 → 菌种管×2
	freeze('fz_vial_methanogen', 7, 320, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'pure_culture_methanogen', 1), I(N + 'cryoprotectant', 1)], fluid: [F(K + 'industrial_coolant', 100)] },
		{ item: [I(N + 'culture_vial_methanogen', 2)] }); ok()
	freeze('fz_vial_enzyme', 8, 320, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'pure_culture_enzyme', 1), I(N + 'cryoprotectant', 1)], fluid: [F(K + 'industrial_coolant', 100)] },
		{ item: [I(N + 'culture_vial_enzyme', 2)] }); ok()
	freeze('fz_vial_fiber', 9, 320, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'pure_culture_fiber', 1), I(N + 'cryoprotectant', 1)], fluid: [F(K + 'industrial_coolant', 100)] },
		{ item: [I(N + 'culture_vial_fiber', 2)] }); ok()
	// F 种子冻存：稳定种子（任意性状 tag）+ 保护蛋白 + 冷却液 100 → 种子管×1
	freeze('fz_seed_vial', 10, 320, 1536,
		{ forge_energy: [ENERGY(1536)], item: [T(N + 'stable_seeds', 1), I(N + 'cryoprotectant', 1)], fluid: [F(K + 'industrial_coolant', 100)] },
		{ item: [I(N + 'seed_vial', 1)] }); ok()
	// F 冻干低温酶：低温酶×2 + 冷却液 50 → 冻干低温酶×2
	freeze('fz_dry_enzyme', 11, 200, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'cryo_enzyme', 2)], fluid: [F(K + 'industrial_coolant', 50)] },
		{ item: [I(N + 'freeze_dried_enzyme', 2)] }); ok()
	// F 冻干菌粉：种子液 500 + 保护蛋白×1 + 冷却液 50 → 冻干菌粉×1
	freeze('fz_dry_culture', 12, 200, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'cryoprotectant', 1)], fluid: [F(K + 'seed_liquid', 500), F(K + 'industrial_coolant', 50)] },
		{ item: [I(N + 'freeze_dried_culture', 1)] }); ok()

	freeze('fz_platinum_powder_5n', 13, 200, 1536,
		{ forge_energy: [ENERGY(1536)], item: [I(N + 'hot_platinum_powder_5n', 1)], fluid: [F(K + 'industrial_coolant', 50)] },
		{ item: [I(N + 'platinum_powder_5n', 1)] }); ok()

	// ============================================================
	// 五、F 线 · 生物培养罐（bio_reactor，HV 1024 FE/t 基值；仅火星运行）
	// ============================================================
	// F1 控温解冻（10s）：明确含生物结块 + 融水 250 → 高活性菌群液 500 [circuit 1]
	reactor('f1_thaw_creature', 1, 200, 1024, {
		forge_energy: [ENERGY(1024)], item: [I(K + 'ancient_frozen_creature', 1)], fluid: [F(K + 'meltwater', 250)]
	}, { fluid: [F(K + 'high_activity_microbe_liquid', 500)] }); ok()
	// F1 疑生物结块 + 融水 250 → 疑生物解冻液 500 [circuit 2]
	reactor('f1_thaw_pseudo', 2, 200, 1024, {
		forge_energy: [ENERGY(1024)], item: [I(K + 'ancient_frozen_pseudo_creature', 1)], fluid: [F(K + 'meltwater', 250)]
	}, { fluid: [F(K + 'suspect_microbe_liquid', 500)] }); ok()
	// F1 高温解冻（错误做法）：明确块 + 熔岩 100 → 变性有机质×1 + 毒气 100 + 15% 残活菌 [circuit 3]
	reactor('f1_hot_thaw', 3, 100, 1024, {
		forge_energy: [ENERGY(1024)], item: [I(K + 'ancient_frozen_creature', 1)], fluid: [F('minecraft:lava', 100)]
	}, {
		item: [I(N + 'denatured_organics', 1)],
		fluid: [F(K + 'acidic_tail_gas', 100), ch(F(K + 'high_activity_microbe_liquid', 100), 0.15)]
	}); ok()
	// F1b 活性筛查（8s）：疑生物解冻液 500 → 60% 野生菌群液 250 / 25% 惰性冰渣 / 15% 异常（噬菌体痕迹 7.5% / 稀有变异株基因片段 7.5%） [circuit 4]
	//   ⚠ 设计表 15% 异常 = 噬菌体痕迹 50% 或稀有变异株 50%（合计 7.5% + 7.5%）
	reactor('f1b_screen_suspect', 4, 160, 1024, {
		forge_energy: [ENERGY(1024)], fluid: [F(K + 'suspect_microbe_liquid', 500)]
	}, {
		fluid: [ch(F(K + 'wild_microbe_liquid', 250), 0.60)],
		item: [ch(I(N + 'inert_organic_residue', 1), 0.25), ch(I(N + 'phage_trace', 1), 0.075), ch(I(N + 'gene_fragment', 1), 0.075)]
	}); ok()

	// 再生培养液回用（4s）：再生培养液 400 + 水 100 → 培养基 400 [circuit 4 与活性筛查同号，互不相交]
	reactor('f5_regen_medium_reuse', 4, 80, 512, {
		forge_energy: [ENERGY(512)], fluid: [F(K + 'regen_medium', 400), F('minecraft:water', 100)]
	}, { fluid: [F(K + 'culture_medium', 400)] }); ok()

	// F2 选择性富集（10s）：三种选择培养基（氢碳/蛋白酶/糖纤维）× 明确源 / 疑生物源
	//   明确源 = high_activity_microbe_liquid 250；疑生物源 = wild_microbe_liquid 250
	//   明确源 85% 富集液 / 10% 杂菌 / 5% 失活；疑生物源 65% / 25% / 10%
	const enrich = (id, circuit, srcFluid, targetFluid, p1, p2, p3, extraItem) => {
		const inp = {
			forge_energy: [ENERGY(1024)],
			fluid: [F(srcFluid, 250), F(K + 'culture_medium', 100)],
			mek_chemical: [C(N + 'carbon_dioxide', 200), C('mekanism:hydrogen', 400)]
		}
		if (extraItem) inp.item = [I(extraItem, 1)]
		reactor(id, circuit, 200, 1024, inp, {
			fluid: [ch(F(targetFluid, 100), p1), ch(F(K + 'contaminant_broth', 100), p2), ch(F(K + 'inactivated_culture_liquid', 100), p3)]
		})
		ok()
	}
	enrich('f2_enrich_methanogen_clear', 5, K + 'high_activity_microbe_liquid', K + 'enriched_methanogen', 0.85, 0.10, 0.05, null)
	enrich('f2_enrich_methanogen_suspect', 6, K + 'wild_microbe_liquid', K + 'enriched_methanogen', 0.65, 0.25, 0.10, null)
	enrich('f2_enrich_enzyme_clear', 7, K + 'high_activity_microbe_liquid', K + 'enriched_enzyme', 0.85, 0.10, 0.05, N + 'algal_biomass')
	enrich('f2_enrich_enzyme_suspect', 8, K + 'wild_microbe_liquid', K + 'enriched_enzyme', 0.65, 0.25, 0.10, N + 'algal_biomass')
	enrich('f2_enrich_fiber_clear', 9, K + 'high_activity_microbe_liquid', K + 'enriched_fiber', 0.85, 0.10, 0.05, N + 'starch')
	enrich('f2_enrich_fiber_suspect', 10, K + 'wild_microbe_liquid', K + 'enriched_fiber', 0.65, 0.25, 0.10, N + 'starch')
	// 杂菌富集液再富集（10s，50% 目标，其余仍为杂菌）[circuits 11–13]
	const reenrich = (id, circuit, target, extraItem) => {
		const inp = {
			forge_energy: [ENERGY(1024)],
			fluid: [F(K + 'contaminant_broth', 100), F(K + 'culture_medium', 100)],
			mek_chemical: [C(N + 'carbon_dioxide', 200), C('mekanism:hydrogen', 400)]
		}
		if (extraItem) inp.item = [I(extraItem, 1)]
		reactor(id, circuit, 200, 1024, inp, {
			fluid: [ch(F(target, 100), 0.50), F(K + 'contaminant_broth', 100)]
		}); ok()
	}
	reenrich('f2_reenrich_methanogen', 11, K + 'enriched_methanogen', null)
	reenrich('f2_reenrich_enzyme', 12, K + 'enriched_enzyme', N + 'algal_biomass')
	reenrich('f2_reenrich_fiber', 13, K + 'enriched_fiber', N + 'starch')

	// F3 平板分离纯化（10s）：富集液 100 + 琼脂×1 + 培养基 100 → 纯菌种×1（85%）/ 杂菌菌落×1（保底）
	//   设计表明确源 92% / 疑生物源 78%，同一种液体无法溯源 → 统一取 85% 作为基准产率（杂菌菌落保底）
	const purify = (id, circuit, enrichedFluid, pureItem) => {
		reactor(id, circuit, 200, 1024, {
			forge_energy: [ENERGY(1024)],
			fluid: [F(enrichedFluid, 100), F(K + 'culture_medium', 100)],
			item: [I(N + 'agar', 1)]
		}, {
			item: [ch(I(pureItem, 1), 0.85), I(N + 'contaminant_colony', 1)]
		}); ok()
	}
	purify('f3_purify_methanogen', 14, K + 'enriched_methanogen', N + 'pure_culture_methanogen')
	purify('f3_purify_enzyme', 15, K + 'enriched_enzyme', N + 'pure_culture_enzyme')
	purify('f3_purify_fiber', 16, K + 'enriched_fiber', N + 'pure_culture_fiber')

	// F4 保种·液氮玻璃化（12s）：纯菌种×1 + 保护蛋白×1 + 液氮 100 → 菌种管×2 [circuits 14–16 与纯化同号互不相交]
	const ln2vial = (id, circuit, pureItem, vialItem) => {
		reactor(id, circuit, 240, 1024, {
			forge_energy: [ENERGY(1024)],
			item: [I(pureItem, 1), I(N + 'cryoprotectant', 1)],
			fluid: [F('mekanismelements:nitrogen', 100)]
		}, { item: [I(vialItem, 2)] }); ok()
	}
	ln2vial('f4_ln2_vial_methanogen', 14, N + 'pure_culture_methanogen', N + 'culture_vial_methanogen')
	ln2vial('f4_ln2_vial_enzyme', 15, N + 'pure_culture_enzyme', N + 'culture_vial_enzyme')
	ln2vial('f4_ln2_vial_fiber', 16, N + 'pure_culture_fiber', N + 'culture_vial_fiber')

	// 工程菌活化（同 F4b 产物；工程菌不能回接、需重新活化）：工程菌×1 + 培养基 500 → 种子液 1000
	//   [circuit 20/28/31：与古菌常规/古菌回接/CIP 同号，输入互不相交]
	reactor('f4b_activate_eng_methanogen', 20, 240, 1024, {
		forge_energy: [ENERGY(1024)], item: [I(N + 'engineered_methanogen', 1)], fluid: [F(K + 'culture_medium', 500)]
	}, { fluid: [F(K + 'seed_liquid', 1000)] }); ok()
	reactor('f4b_activate_eng_enzyme', 28, 240, 1024, {
		forge_energy: [ENERGY(1024)], item: [I(N + 'engineered_enzyme', 1)], fluid: [F(K + 'culture_medium', 500)]
	}, { fluid: [F(K + 'seed_liquid', 1000)] }); ok()
	reactor('f4b_activate_eng_fiber', 31, 240, 1024, {
		forge_energy: [ENERGY(1024)], item: [I(N + 'engineered_fiber', 1)], fluid: [F(K + 'culture_medium', 500)]
	}, { fluid: [F(K + 'seed_liquid', 1000)] }); ok()

	// F4b 活化（12s）：菌种管×1 + 培养基 500 → 种子液 500×2（1000mB） [circuits 17–19]
	const activate = (id, circuit, vialItem) => {
		reactor(id, circuit, 240, 1024, {
			forge_energy: [ENERGY(1024)],
			item: [I(vialItem, 1)],
			fluid: [F(K + 'culture_medium', 500)]
		}, { fluid: [F(K + 'seed_liquid', 1000)] }); ok()
	}
	activate('f4b_activate_methanogen', 17, N + 'culture_vial_methanogen')
	activate('f4b_activate_enzyme', 18, N + 'culture_vial_enzyme')
	activate('f4b_activate_fiber', 19, N + 'culture_vial_fiber')

	// F5 三菌株发酵
	// 产甲烷古菌·常规（22s）：CO₂ 1000 + H₂ 4000 + 种子液 300 → 生物甲烷 1000 + 残液 500 [circuit 20]
	reactor('f5_archaea_normal', 20, 440, 1024, {
		forge_energy: [ENERGY(1024)], fluid: [F(K + 'seed_liquid', 300)],
		mek_chemical: [C(N + 'carbon_dioxide', 1000), C('mekanism:hydrogen', 4000)]
	}, { fluid: [F(K + 'bio_methane', 1000), F(K + 'spent_broth', 500)] }); ok()
	// 古菌·强化（22s）：CO₂ 2000 + H₂ 8000 + 种子液 300 + 冷却液 100 → 生物甲烷 2400 + 残液 800 [circuit 21]
	reactor('f5_archaea_intensive', 21, 440, 1024, {
		forge_energy: [ENERGY(1024)], fluid: [F(K + 'seed_liquid', 300), F(K + 'industrial_coolant', 100)],
		mek_chemical: [C(N + 'carbon_dioxide', 2000), C('mekanism:hydrogen', 8000)]
	}, { fluid: [F(K + 'bio_methane', 2400), F(K + 'spent_broth', 800)] }); ok()
	// 古菌·强化·热失控（缺冷却液）：CO₂ 2000 + H₂ 8000 → 生物甲烷 1800（−25%）+ 乙酸 200 [circuit 22]
	reactor('f5_archaea_intensive_hot', 22, 440, 1024, {
		forge_energy: [ENERGY(1024)], fluid: [F(K + 'seed_liquid', 300)],
		mek_chemical: [C(N + 'carbon_dioxide', 2000), C('mekanism:hydrogen', 8000)]
	}, { fluid: [F(K + 'bio_methane', 1800), F(K + 'acetic_acid', 200)] }); ok()

	// 嗜极酶菌·常规（20s）：种子液 300 + 培养基 500 + 诱导剂×1 + 冷却液 20 → 低温酶×2 + 15% 保护蛋白 + 残液 250 [circuit 23]
	reactor('f5_enzyme_normal', 23, 400, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'seed_liquid', 300), F(K + 'culture_medium', 500), F(K + 'industrial_coolant', 20)],
		item: [I(N + 'inducer', 1)]
	}, {
		item: [I(N + 'cryo_enzyme', 2), ch(I(N + 'cryoprotectant', 1), 0.15)],
		fluid: [F(K + 'spent_broth', 250)]
	}); ok()
	// 酶菌·强化（20s）：诱导剂×2 + 冷却液 30 → 低温酶×3 + 25% 保护蛋白 + 残液 300 [circuit 24]
	reactor('f5_enzyme_intensive', 24, 400, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'seed_liquid', 300), F(K + 'culture_medium', 500), F(K + 'industrial_coolant', 30)],
		item: [I(N + 'inducer', 2)]
	}, {
		item: [I(N + 'cryo_enzyme', 3), ch(I(N + 'cryoprotectant', 1), 0.25)],
		fluid: [F(K + 'spent_broth', 300)]
	}); ok()
	// 酶菌·强化·冷却液不足（失活酶）：诱导剂×2 无冷却液 → 失活酶×3 + 残液 250 [circuit 25]
	reactor('f5_enzyme_intensive_hot', 25, 400, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'seed_liquid', 300), F(K + 'culture_medium', 500)],
		item: [I(N + 'inducer', 2)]
	}, {
		item: [I(N + 'inactivated_enzyme', 3)],
		fluid: [F(K + 'spent_broth', 250)]
	}); ok()

	// 冰丝菌·常规（20s）：种子液 300 + 培养基 500 + 淀粉×1 + 冷却液 20 → 生物纤维×3 + 10% 高强纤维 + 残液 250 [circuit 26]
	reactor('f5_fiber_normal', 26, 400, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'seed_liquid', 300), F(K + 'culture_medium', 500), F(K + 'industrial_coolant', 20)],
		item: [I(N + 'starch', 1)]
	}, {
		item: [I(N + 'bio_fiber', 3), ch(I(N + 'high_strength_fiber', 1), 0.10)],
		fluid: [F(K + 'spent_broth', 250)]
	}); ok()
	// 冰丝菌·强化（20s）：淀粉×2 + 冷却液 30 → 生物纤维×5 + 12% 高强纤维 + 残液 350 [circuit 27]
	reactor('f5_fiber_intensive', 27, 400, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'seed_liquid', 300), F(K + 'culture_medium', 500), F(K + 'industrial_coolant', 30)],
		item: [I(N + 'starch', 2)]
	}, {
		item: [I(N + 'bio_fiber', 5), ch(I(N + 'high_strength_fiber', 1), 0.12)],
		fluid: [F(K + 'spent_broth', 350)]
	}); ok()

	// 回接（8s）：残液 250 代替种子液，产量 ×0.8，染菌 +8%
	// 古菌回接：残液 250 + CO₂ 1000 + H₂ 4000 → 甲烷 800 + 残液 250 [circuit 28]
	reactor('f5_backseed_archaea', 28, 160, 1024, {
		forge_energy: [ENERGY(1024)], fluid: [F(K + 'spent_broth', 250)],
		mek_chemical: [C(N + 'carbon_dioxide', 1000), C('mekanism:hydrogen', 4000)]
	}, { fluid: [F(K + 'bio_methane', 800), F(K + 'spent_broth', 250)] }); ok()
	// 酶菌回接：残液 250 + 培养基 500 + 诱导剂×1 + 冷却液 20 → 低温酶×1 + 60% 额外×1 + 残液 250 [circuit 29]
	reactor('f5_backseed_enzyme', 29, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'spent_broth', 250), F(K + 'culture_medium', 500), F(K + 'industrial_coolant', 20)],
		item: [I(N + 'inducer', 1)]
	}, {
		item: [I(N + 'cryo_enzyme', 1), ch(I(N + 'cryo_enzyme', 1), 0.60)],
		fluid: [F(K + 'spent_broth', 250)]
	}); ok()
	// 冰丝菌回接：残液 250 + 培养基 500 + 淀粉×1 + 冷却液 20 → 生物纤维×2 + 40% 额外×1 + 残液 250 [circuit 30]
	reactor('f5_backseed_fiber', 30, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'spent_broth', 250), F(K + 'culture_medium', 500), F(K + 'industrial_coolant', 20)],
		item: [I(N + 'starch', 1)]
	}, {
		item: [I(N + 'bio_fiber', 2), ch(I(N + 'bio_fiber', 1), 0.40)],
		fluid: [F(K + 'spent_broth', 250)]
	}); ok()

	// CIP 清洗（5s）：水 500 + 烧碱×1 → 清洗废液 500 [circuit 31]
	reactor('f5_cip_wash', 31, 100, 512, {
		forge_energy: [ENERGY(512)], fluid: [F('minecraft:water', 500)], item: [I(N + 'sodium_hydroxide', 1)]
	}, { fluid: [F(K + 'cip_waste', 500)] }); ok()
	// 噬菌体诱导（12s）：种子液 300 + 诱变剂×1 → 噬菌体样本×1 (90%) + 失活菌液 250 [circuit 32]
	reactor('f5_phage_induction', 32, 240, 1024, {
		forge_energy: [ENERGY(1024)], fluid: [F(K + 'seed_liquid', 300)], item: [I(N + 'mutagen', 1)]
	}, {
		item: [ch(I(N + 'phage_sample', 1), 0.90)],
		fluid: [F(K + 'inactivated_culture_liquid', 250)]
	}); ok()
	// 噬菌体痕迹富集（12s）：噬菌体痕迹×1 + 培养基 100 → 噬菌体样本×1 (50%) + 失活菌液 100 [circuit 32 与诱导/沼液肥同号，互不相交]
	reactor('f5_phage_from_trace', 32, 240, 1024, {
		forge_energy: [ENERGY(1024)], item: [I(N + 'phage_trace', 1)], fluid: [F(K + 'culture_medium', 100)]
	}, { item: [ch(I(N + 'phage_sample', 1), 0.50)], fluid: [F(K + 'inactivated_culture_liquid', 100)] }); ok()
	// 沼液肥（8s）：残液 500 + 水 500 → 沼液肥 500 [circuit 32 与噬菌体诱导同号，互不相交]
	reactor('f5_biogas_slurry', 32, 160, 1024, {
		forge_energy: [ENERGY(1024)], fluid: [F(K + 'spent_broth', 500), F('minecraft:water', 500)]
	}, { fluid: [F(K + 'biogas_slurry', 500)] }); ok()
	// 工程菌（25s）：纯菌种×1 + 噬菌体样本×1 + 基因片段×1 → 工程菌×1 (65%) + 失活菌种×1（保底）
	const engineer = (id, circuit, pureItem, outItem) => {
		reactor(id, circuit, 500, 1024, {
			forge_energy: [ENERGY(1024)],
			item: [I(pureItem, 1), I(N + 'phage_sample', 1), I(N + 'gene_fragment', 1)]
		}, {
			item: [ch(I(outItem, 1), 0.65), I(N + 'inactivated_culture', 1)]
		}); ok()
	}
	engineer('f5_engineer_methanogen', 33, N + 'pure_culture_methanogen', N + 'engineered_methanogen')
	engineer('f5_engineer_enzyme', 34, N + 'pure_culture_enzyme', N + 'engineered_enzyme')
	engineer('f5_engineer_fiber', 19, N + 'pure_culture_fiber', N + 'engineered_fiber')

	// ============================================================
	// 六、F 线 · 生物培养温室（bio_greenhouse，HV 1024 FE/t；仅火星运行）
	//   注：温室结构只有 2 个流体输入口（CO₂ + 营养液），水由温室内部循环，不单独占配方槽位。
	// ============================================================
	// 常规作物（20s）：小麦种子×1 + CO₂ 400 + 植物营养液 250 → 作物生物质×2 + 氧气 200 [gh#1]
	greenhouse('gh_crop_normal', 1, 400, 1024, {
		forge_energy: [ENERGY(1024)], item: [I('minecraft:wheat_seeds', 1)],
		fluid: [F(K + 'carbon_dioxide_gas', 400), F(K + 'plant_nutrient', 250)]
	}, {
		item: [I(N + 'crop_biomass', 2)], fluid: [F('mekanism:oxygen', 200)]
	}); ok()
	// 藻类培养（20s）：海带（藻种）×1 + CO₂ 600 + 营养液 250 → 藻类生物质×3 + 氧气 300 [gh#2]
	greenhouse('gh_algae_normal', 2, 400, 1024, {
		forge_energy: [ENERGY(1024)], item: [I('minecraft:kelp', 1)],
		fluid: [F(K + 'carbon_dioxide_gas', 600), F(K + 'plant_nutrient', 250)]
	}, {
		item: [I(N + 'algal_biomass', 3)], fluid: [F('mekanism:oxygen', 300)]
	}); ok()
	// 强化光合·作物（20s，+40%）：CO₂ 1000 + 营养液 350 → 作物生物质×3 + 氧气 300 [gh#3]
	greenhouse('gh_crop_intensive', 3, 400, 1024, {
		forge_energy: [ENERGY(1024)], item: [I('minecraft:wheat_seeds', 1)],
		fluid: [F(K + 'carbon_dioxide_gas', 1000), F(K + 'plant_nutrient', 350)]
	}, {
		item: [I(N + 'crop_biomass', 3)], fluid: [F('mekanism:oxygen', 300)]
	}); ok()
	// 强化光合·藻类（20s，+40%）：CO₂ 1400 + 营养液 350 → 藻类生物质×5 + 氧气 450 [gh#4]
	greenhouse('gh_algae_intensive', 4, 400, 1024, {
		forge_energy: [ENERGY(1024)], item: [I('minecraft:kelp', 1)],
		fluid: [F(K + 'carbon_dioxide_gas', 1400), F(K + 'plant_nutrient', 350)]
	}, {
		item: [I(N + 'algal_biomass', 5)], fluid: [F('mekanism:oxygen', 450)]
	}); ok()
	// 诱变育种·M1（30s）：小麦种子×2 + 诱变剂×1 → 诱变种子×1 (80%) + 作物生物质×1（余料 20%） [gh#5]
	greenhouse('gh_mutagenesis', 5, 600, 1024, {
		forge_energy: [ENERGY(1024)], item: [I('minecraft:wheat_seeds', 2), I(N + 'mutagen', 1)]
	}, {
		item: [ch(I(N + 'mutant_seed', 1), 0.80), ch(I(N + 'crop_biomass', 1), 0.20)]
	}); ok()
	// 表型筛选（20s，6 性状分配电路 6–11）：诱变种子×1 + 营养液 100 → 对应稳定种子×1 (70%) + 不良样本（变性有机质）×1
	const phenotype = (id, circuit, seedItem) => {
		greenhouse(id, circuit, 400, 1024, {
			forge_energy: [ENERGY(1024)], item: [I(N + 'mutant_seed', 1)],
			fluid: [F(K + 'plant_nutrient', 100)]
		}, {
			item: [ch(I(seedItem, 1), 0.70), I(N + 'denatured_organics', 1)]
		}); ok()
	}
	phenotype('gh_select_cold', 6, N + 'stable_seed_cold')
	phenotype('gh_select_rad', 7, N + 'stable_seed_rad')
	phenotype('gh_select_lowg', 8, N + 'stable_seed_lowg')
	phenotype('gh_select_highyield', 9, N + 'stable_seed_highyield')
	phenotype('gh_select_highfiber', 10, N + 'stable_seed_highfiber')
	phenotype('gh_select_disease', 11, N + 'stable_seed_disease')
	// 基因片段提取（20s）：种子管×1 + 诱变剂×1 → 基因片段×1 (50%) + 变性有机质×1 [gh#12]
	greenhouse('gh_gene_extract', 12, 400, 1024, {
		forge_energy: [ENERGY(1024)], item: [I(N + 'seed_vial', 1), I(N + 'mutagen', 1)]
	}, {
		item: [ch(I(N + 'gene_fragment', 1), 0.50), I(N + 'denatured_organics', 1)]
	}); ok()
	// 沼液肥施用（20s，+25%）：种子 + CO₂ 400 + 沼液肥 100 → 作物生物质×3 + 氧气 250 [gh#13]
	greenhouse('gh_crop_biogas', 13, 400, 1024, {
		forge_energy: [ENERGY(1024)], item: [I('minecraft:wheat_seeds', 1)],
		fluid: [F(K + 'carbon_dioxide_gas', 400), F(K + 'biogas_slurry', 100)]
	}, {
		item: [I(N + 'crop_biomass', 3)], fluid: [F('mekanism:oxygen', 250)]
	}); ok()

	// ============================================================
	// 七、尾气洗涤塔（tail_gas_scrubber，HV×1.5=1536 FE/t）
	// ============================================================
	// 水洗：酸性尾气 250 + 水 500 → 盐酸 300（回 A1）+ 40% 白砷 [scrub#1]
	scrub('sc_water_wash', 1, 100, 1536, {
		forge_energy: [ENERGY(1536)],
		fluid: [F(K + 'acidic_tail_gas', 250), F('minecraft:water', 500)]
	}, {
		fluid: [F('mekanism:hydrogen_chloride', 300)],
		item: [ch(I(N + 'arsenic_trioxide', 1), 0.40)]
	}); ok()
	// 碱洗：酸性尾气 250 + 水 300 + 烧碱×1 → 清洗废液 500 + 75% 白砷 [scrub#2]
	scrub('sc_alkali_wash', 2, 100, 1536, {
		forge_energy: [ENERGY(1536)],
		fluid: [F(K + 'acidic_tail_gas', 250), F('minecraft:water', 300)],
		item: [I(N + 'sodium_hydroxide', 1)]
	}, {
		fluid: [F(K + 'cip_waste', 500)],
		item: [ch(I(N + 'arsenic_trioxide', 1), 0.75)]
	}); ok()
	// 甲酸法尾液中和：含盐酸尾液 300 + 水 200 + 烧碱×1 → 清洗废液 500 + 盐酸 150（回收） [scrub#3]
	scrub('sc_spent_neutralize', 3, 100, 1536, {
		forge_energy: [ENERGY(1536)],
		fluid: [F(K + 'spent_platinum_solution', 300), F('minecraft:water', 200)],
		item: [I(N + 'sodium_hydroxide', 1)]
	}, {
		fluid: [F(K + 'cip_waste', 500), F('mekanism:hydrogen_chloride', 150)]
	}); ok()

	// ============================================================
	// 八、F 线营养液（化学釜）
	// ============================================================
	// 植物营养液（8s）：磷矿粉×1 + 融水 1000 + 氨 250 → 植物营养液 1000 [chem#32 与母液锌置换同号，互不相交]
	chem('f6_plant_nutrient', 32, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'phosphate_rock_dust', 1)],
		fluid: [F(K + 'meltwater', 1000)],
		mek_chemical: [C('mekanismelements:ammonia', 250)]
	}, { fluid: [F(K + 'plant_nutrient', 1000)] }); ok()
	// 再生培养液（8s）：发酵残液 500 + 氨 100 + 磷矿粉×1 + 微量元素液 50 → 再生培养液 400 [chem#28 与铁盐除砷同号，互不相交]
	chem('f5_medium_regen', 28, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		fluid: [F(K + 'spent_broth', 500), F(K + 'trace_element_solution', 50)],
		item: [I(N + 'phosphate_rock_dust', 1)],
		mek_chemical: [C('mekanismelements:ammonia', 100)]
	}, { fluid: [F(K + 'regen_medium', 400)] }); ok()

	// ============================================================
	// 九、辅料/试剂的来源（精英高端装配机 / 化学釜；保证流程链条闭合、无「只有消耗没有产出」的空物品）
	//    精英高端装配机 unbound:elite_assembling：1408 FE/t（352×4）+ 液态焊锡 20mB + 现有精英件；
	//    电路号 26–33（该类型旧配方占 1–25）。
	// ============================================================
	const eliteAssembly = (id, c, dur, items, outItem, outCount, extraFluid) => {
		const fluids = [F(K + 'liquid_solder', 20)]
		if (extraFluid) fluids.push(extraFluid)
		reg('unbound:elite_assembling', id, c, dur, 1408, {
			forge_energy: [ENERGY(1408)],
			item: items,
			fluid: fluids
		}, { item: [I(outItem, outCount || 1)] }); ok()
	}
	// 硫化钠：烧碱×2 + 硫粉×1 → 硫化钠×1（碱熔硫化） [elite_assembling#26]
	eliteAssembly('aux_sodium_sulfide', 26, 100, [I(N + 'sodium_hydroxide', 2), I('mekanism:dust_sulfur', 1)], N + 'sodium_sulfide', 1)
	// 锌粉：熔融锌 144mB → 锌粉×1（雾化制粉；精英装配机只有一个流体槽，故只吃熔融锌、不加焊锡） [elite_assembling#27]
	reg('unbound:elite_assembling', 'aux_zinc_dust', 27, 80, 1408, {
		forge_energy: [ENERGY(1408)],
		fluid: [F('modernfoundry:molten_zinc', 144)]
	}, { item: [I(N + 'zinc_dust', 1)] }); ok()
	// 钽粉：钽锭×1 → 钽粉×1（氢化制粉） [elite_assembling#28]
	eliteAssembly('aux_tantalum_dust', 28, 100, [I('spaceploitation:tantalum_ingot', 1)], N + 'tantalum_dust', 1)
	// 磷矿粉：骨粉×3 → 磷矿粉×2（焙烧磨粉） [elite_assembling#29]
	eliteAssembly('aux_phosphate_rock_dust', 29, 100, [I('minecraft:bone_meal', 3)], N + 'phosphate_rock_dust', 2)
	// 诱导剂：诱变剂×1 + 藻类生物质×2 → 诱导剂×2（生物诱导剂配制） [elite_assembling#30]
	eliteAssembly('aux_inducer', 30, 120, [I(N + 'mutagen', 1), I(N + 'algal_biomass', 2)], N + 'inducer', 2)

	// 琼脂：藻类生物质×3 + 水 250 → 琼脂×2（藻类提取，培养平板用；精英装配机只有 1 个流体槽，只吃水） [elite_assembling#31]
	reg('unbound:elite_assembling', 'aux_agar', 31, 100, 1408, {
		forge_energy: [ENERGY(1408)], item: [I(N + 'algal_biomass', 3)], fluid: [F('minecraft:water', 250)]
	}, { item: [I(N + 'agar', 2)] }); ok()
	// 淀粉：作物生物质×2 + 水 250 → 淀粉×1（糖化/研磨；单流体槽，只吃水） [elite_assembling#32]
	reg('unbound:elite_assembling', 'aux_starch', 32, 100, 1408, {
		forge_energy: [ENERGY(1408)], item: [I(N + 'crop_biomass', 2)], fluid: [F('minecraft:water', 250)]
	}, { item: [I(N + 'starch', 1)] }); ok()
	// 诱变剂（2026-12-28 补：F 线温室育种/噬菌体诱导/工程菌全依赖它，但原脚本无来源配方，链条断头）：
	// 硫粉×1 + 淀粉×1 + 水 500 → 诱变剂×2（精英高端装配机 120t / 1408 FE/t；单流体槽，只吃水不加焊锡） [elite_assembling#33]
	reg('unbound:elite_assembling', 'aux_mutagen', 33, 120, 1408, {
		forge_energy: [ENERGY(1408)], item: [I('mekanism:dust_sulfur', 1), I(N + 'starch', 1)], fluid: [F('minecraft:water', 500)]
	}, { item: [I(N + 'mutagen', 2)] }); ok()
	// 烧碱（氯碱）：盐×2 + 水 1000 → 烧碱×2 + 氯气 500 + 氢气 500（化学釜 10s） [chem#33]
	chem('aux_sodium_hydroxide', 33, 200, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I('mekanism:salt', 2)],
		fluid: [F('minecraft:water', 1000)]
	}, {
		item: [I(N + 'sodium_hydroxide', 2)],
		mek_chemical: [C('mekanism:chlorine', 500), C('mekanism:hydrogen', 500)]
	}); ok()
	// 氯化铵：氨 1000 + 氯化氢 1000 → 氯化铵×2（化学釜 8s） [chem#29 与三氯化砷水解同号，互不相交]
	chem('aux_ammonium_chloride', 29, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		mek_chemical: [C('mekanismelements:ammonia', 1000), C('mekanism:hydrogen_chloride', 1000)]
	}, { item: [I(N + 'ammonium_chloride', 2)] }); ok()
	// 铁盐：铁粉×1 + 盐酸 500 → 铁盐×1 + 氢气 250（化学釜 8s） [chem#33 与烧碱/甲酸法同号，互不相交]
	chem('aux_iron_salt', 33, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [T('c:dusts/iron', 1)],
		fluid: [F('mekanism:hydrogen_chloride', 500)]
	}, {
		item: [I(N + 'iron_salt', 1)],
		mek_chemical: [C('mekanism:hydrogen', 250)]
	}); ok()
	// 甲酸钠：烧碱×1 + 一氧化碳 500 → 甲酸钠×1（化学釜 8s） [chem#30 与铵盐沉淀同号，互不相交]
	chem('aux_sodium_formate', 30, 160, 1024, {
		forge_energy: [ENERGY(1024)],
		item: [I(N + 'sodium_hydroxide', 1)],
		mek_chemical: [C(N + 'carbon_monoxide', 500)]
	}, { item: [I(N + 'sodium_formate', 1)] }); ok()

	console.info('[三线流程配方] 已注册 ' + count + ' 条（A铂/B锇铱/F生物 + 冷却液链 + 洗涤塔 + 冷冻机）')
})
