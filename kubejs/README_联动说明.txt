========================================================
Unbound 整合包 · 联动改造说明（v3 · 2026-11-22）
========================================================

【这个文件夹里有什么】

  kubejs/
    server_scripts/recipes.js   配方改造（合金炉+装配机）
    server_scripts/tags.js      矿辞统一
    server_scripts/main.js      模组自带示例（可无视）
    data/kubejs/                矿物生成数据包（32个JSON）
    README_联动说明.txt         本文件

【怎么生效】

  改配方 / 标签（server_scripts）：
      游戏内输入 /reload 立即生效，不用重启。

  改矿物生成（data/kubejs）：
      退出存档重新进入（或重启游戏）即可生效。
      注意：矿物只影响【新生成的区块】，老地形不会变。

【改动内容一览】

  配方（进游戏 JEI 里直接能看到）：
    · 合金炉：船体板 / 配线 / 耐热砖 / 铜齿轮 / 铜管 → 粉末压制
    · 合金炉：光学玻璃（熔炉/高炉直烧已删，机器限定）
    · ltxi 装配机：电路板（工作台版已删；酸液蚀刻版保留当冒险线）
    · ltxi 装配机：涡轮泵 / 航电 / 聚变线圈（要铌锭）
    · ltxi 装配机：星舰四大结构件（核心/驾驶舱/框架/驱动）
    · 驾驶舱要空间站舷窗×2（舷窗=船体板+光学玻璃）
    · ltxi T1 电路改为 钛2+铜2+铁2+红石2+石英1（T2 电路保留原版手搓）
    · 粉碎统一：Unbound 破碎机 mk1/mk2 退役（机器+配方全删），
      38 条粉碎功能原样迁入 EnderIO 破碎机（SAG Mill）
    · 粉碎机分级（等级拉开）：
      - SAG Mill（前期）：通用矿→原矿×2（期望），研磨球最高加成到约 2.4 倍
      - ltxi 研磨机（T2）：钛/铌矿→矿粒×3 + 35%概率原矿（期望约 3.35 倍）；
        原版矿的研磨配方已删（与 SAG 重复），研磨机只吃钛/铌+生物材料
    · 机器本体分级锁（格雷式材料链）：破碎机/合金炉/斯特林发电机
      本体配方嵌入 basic 电容 —— 材料链：
      深挖深板岩 → 火上工艺烧无限微粒 → 电容（微粒+铜+金粒）→ 机器本体
    · 能量管道统一：EU 传输节点/传输管配方删除，只用 EnderIO 导管；
      EU 无线充电器保留；Unbound 非加工类机器（燃料库/生物反应器等）全部保留
    · 耐热砖的两条打怪变体保留
    · 矿粉统一（对着 jar 实查后定案）：
      - 金属矿粉只有 EnderIO 一套（powdered_*），ltxi 研磨机出"矿粒"不是粉 → 无冲突
      - 煤粉统一为 EnderIO 标准煤粉 c:dusts/coal：ltxi 碳粉退役
        （删 ltxi 磨煤配方；石板钢/鱼饵升级4/5 三处改吃煤粉标签）
      - 深板岩粉只有 ltxi 有对应物 → 不动，仍是研磨机专属（石板钢必过 T2 研磨机）

  【机器等级表 —— 后面写任务书按这个排】
    T0  EU 生存发电机（圆石级）          前电力时代电源，无机器链要求
                                        煤=16万FE（燃烧倍率100→20已调低，慢但省）
    T1.5 EnderIO 三件套                  门槛：basic电容=材料熔合室产出（2.13节，电容链
                                        全部退出工作台：basic→材料熔合室(T2，一次×4)，
                                        double_layer→化学实验室(T2.5，通氧+双充能合金锭→产出×2)
                                        octadic→装配机(T3，高级件保持×1)，octadic→装配机(T3)）
                                        → EnderIO 机器实际排在 ltxi T2 机器之后
    T1.5 电容升级链                      升级电容：basic → double_layer → octadic（机器速度随档）
                                        电容库方块：basic / advanced / vibrant capacitor bank
    T1.5 EU 熔炉发电机                   machine_block 已挂电容锁；煤=16万FE 但 40FE/t
                                        （和生存发电机同总能量、8倍功率=明确升级方向）
    T1.5 EU 杂主题发电机×5               料理/粉红/黏液/寒冰/死亡（基底熔炉发电机，玩具机保持廉价）
    T1.5 EU 磨系（水/风/火/岩浆磨）      redstone_gear 已挂无限微粒
    T2  ltxi 研磨机 / 数字炉 / 材料熔合室 门槛：T1电路+钛齿轮（手搓可达，无死锁）；
                                        研磨产出钛/铌 3.35 倍；材料熔合室=电容产线起点
    T2  EU 发电机第一档                  岩浆（升级链：熔炉→岩浆）/爆炸/药水 ← basic电容
                                        爆炸系燃料已削弱：TNT 51.2万→24万FE
    T2.5 ltxi 电离心机                   门槛：T2电路+钛玻璃（熔合机产物）
    T2.5 EU 发电机第二档                 末影/超频/附魔提取/口臭 ← double_layer电容
                                        超频发电机 FE/燃烧刻 40→60（高功率吞吐）
    T3  EU 炽热红石发电机                升级链：岩浆→炽热红石 ← double_layer电容（3200 FE/t）
    T3  ltxi 装配机                      门槛：T2电路+光学件（含crafter）；产出全部 T3 组件
    T3  EU 末影采石场                    门槛：末影核心+钻石蚀刻矩阵+热能泵
    T4  EU 下界之星发电机                ← octadic电容（4000 FE/t，单星960万FE，顶配电源）
    T4  星舰结构件（装配机）             门槛：T2电路+航电+聚合锭；登月材料链
    T5  AE2 样板自动化                   前面全部自动化的奖励
    【载具/模块等级表（对着 jar 实查定案）】
      硬门槛（mod 代码写死，改不动）：火箭按 Route 距离分级——月球火箭只到月球，
        行星火箭到内行星，重型到远轨道，深空到外缘；选航线时直接拒绝"飞不了那么远"
      软惩罚（原版自带，正是"想去哪去哪但环境收拾你"）：
        - 没装着陆腿 → 再入时箭体烧毁，只剩空油箱的驾驶舱落地
        - 太阳附近 → 船体过热 115% 起，模块逐个烧毁（先冷aptitude再烧件）
        - 缺冷却剂/燃料硬闯深域 → 上升全程烧蚀船体
        - 紧急信标缺星尘 → 跳跃烧掉 3/4 船体
        - 磁星 → 无磁屏蔽模块则扫描/跳跃/武器全瘫
        - 黑洞/暗物质 → 无引力锚模块则潮汐撕船
        - 深渊/裂隙深层 → 缺"夹克/龙骨"容器直接禁止进入
        - 星舰 Hull 有耐久：撞石/坠机磨损，用航路金属修理，可彻底报废（残骸可修复）
        - 宇航服环境链：金星要冷却+抗酸、巨行星要加热、木星要反重力，缺了就掉血
      材料梯度（2.11 节，KubeJS 已改 16 条配方）：
        宇航服线（登月装备）：电路全升 ltxi T1，电池组嵌 basic 电容
        火箭模块线（去行星）：着陆腿/太阳能板吃钛锭，生命维持/表面扫描/返回段吃 T2 电路，
          电池组嵌 basic 电容，乘客座用空间站舷窗，助推段+钛
      星舰模块：原版已按 Tier I（航路金属）/II（带内矿）/III（深空稀有物）分材料，不改
    【采矿梯队（EU 内置，无外挂模组）—— 2.12 节】
      T1.5 机械采矿机        发射器+共鸣红石晶体+铁镝+basic电容+T1电路（前期自动挖）
      T3   末影采石场        末影核心+钻石蚀刻矩阵+热能泵（区块级采石，原版门槛保留）
                           9种升级链（要附魔镐）：速度×3/时运×3/精准/world_hole
                           world_hole（挖穿世界）：升级底座+垃圾桶+double_layer电容×2+T2电路
      T5   量子采石场        【虚空采矿顶配，全包最贵机器】
                           配方：octadic电容×4 + ltxi T3电路×2 + 机器核心Mk2 + 末地石 + 魔法雪球
                           （机器核心Mk2内含月光石=必须上过月球；全面贵过末影采石场）
                           ★隐藏维度强化：镜像维度群系换成我们的16个副本群系，
                             内含全部9种星球矿（铌/钴/钒/硫/碲/钨/锰/深铜/深镍）
                             → 一台机器在主世界虚空挖全科技树矿物
                           功耗 40000 FE/t（2格/刻×20000FE/格）—— 下界之星发电机阵列起步
                           隐藏维度文件：kubejs/data/excessive_utilities/dimension/quantum_quarry.json
                             + kubejs/data/kubejs/worldgen/biome/quantum_*.json（16个群系副本）
                             + kubejs/data/kubejs/tags/worldgen/biome/quantum_void_biomes.json
                           注意：改动 worldgen 类文件要【重启游戏】，/reload 不生效
    【产出数量原则（2.14 节落实）：贵机器造基础件=高产出，造高级件=低产出】
      装配机 T1 电路 ×4（原版×2） / T2 电路 ×3（原版×2） / T3 电路及以上 ×1
      材料熔合室 basic 电容 ×4 / 化学实验室 double_layer ×2 / 装配机 octadic ×1
    【植物养殖（2.15 节）—— 无需外挂模组】
      ltxi 数字花园（Bio/ARU Garden，制造机合成）= 植物养殖机：种子不消耗+水 → 持续产出
      原生 75 条配方已覆盖 LT 全部植物需求：甘蔗/竹子→树脂质生物质→聚合锭线；
        硫酸浆果→酸性生物质→维里酸线
      2.15 节扩展：农夫乐事作物进花园——大米(1稻穗+1000mB水→2)、番茄(种子→3)、
        洋葱(→2)、卷心菜(种子→2)；格式严格镜像原版 farming 模式
      EnderIO 农业站(T1.5)=世界内种植田园线；数字花园(T3)=室内工业化线，互补不撞车
    【Unbound 自动装配机退役（1.5b 节 + 结构模板覆盖）】
      Auto-Assembler Mk1-4 配方全部删除：组件材料线已迁出（基础件→EnderIO合金炉，
        高级件→ltxi装配机），mk2-4 是 mk1 升级链断供即死，无其他配方引用
      ★功能定位核实：反编译 AssemblerBlockEntity → 只跑 CraftingRecipe.matches +
        CraftingInput = 纯自动工作台，AE2 样板供应/分子装配室全面碾压 → 彻底退役
      ★空间站工作台模块奖励替换：反编译+全包扫描确认唯一来源是
        data/unbound/structure/space/station_own_workshop/0_0.nbt（palette[6] 内置一台
        assembler_mk1，自定义 grid ByteArray 格式，1144字节=11x8x13）→ 已用 KubeJS 数据包
        覆盖该模板（kubejs/data/unbound/structure/space/station_own_workshop/0_0.nbt），
        只改 palette[6] 方块名为 ltxi:assembler（网格字节不动）→ 工作台模块奖励
        从"合成台复制品"升级为 ltxi 装配机（科技树核心 T3 机，需 FE 供电），
        工作台合成配方 station_kit_workshop 本身不含装配机，不受影响
      前中期散件合成回手搓——任务书里可安排"工作台铺开"的过渡体验
    注：储能三级并行不冲突——电容bank(T1-T2) → ltxi电池阵列(T2电化学物) → AE2 能量(T5)
    注：EU发电机燃料数值都在数据包JSON里（kubejs可改）；本体FE/t在
        config/excessive_utilities-server.toml（改了要重启游戏，/reload无效）
    注：彩虹发电机（2500万FE/t）是多人彩蛋机，未调整

  矿物（新区块生效）：
    · 钛：主世界 10簇→4簇（变稀有）
    · 铌：末地移除 → 只生成在月球
    · 深铜/镍/锰 → 月球；钴/钒 → 火星；硫 → 木卫一；碲 → 水星
    · 钨 → 地狱深渊世界（要深潜钟）
    · 深渊保留：铂 / 钇 / 钼 / 深渊水晶 / 热能水晶 / 锰结核田
    · 深渊版铁/金/红石/钻石等变体矿删除

【排查问题】

  1. 配方不见了？
     → 看这行日志：Added X recipes, removed Y recipes
     位置：logs/latest.log（游戏崩了也有）
  2. 脚本报错？
     → logs/kubejs/server.log 会写明是哪个文件哪一行
  3. 想导出看看数据包长什么样？
     → 游戏内 /kubejs export，结果在 kubejs/exported/

【想调难度？】

  · 钛太稀/太密：data/kubejs/worldgen/placed_feature/titanium_ore_rare.json
    里的 "count": 4 改大改小
  · 月球矿太富：add_moon_*.json 对应 placed_feature 的 count
  · 觉得某个机器配方太贵：recipes.js 里找对应注释行改数量

【MMCR 多方块机器（v1 · 2026-11-22 新增）】

  新模组：mods/mmcr-neoforge-mc1.21.1-0.1.8.jar（Modular Machinery: Community Refoxed）
    · 国产 NeoForge 多方块框架，1.21.1 专用，无强制前置
    · KubeJS 集成：机器/结构/配方全脚本定义，/reload 热更新（新方块注册除外）
    · 官方示例：https://github.com/Nibelungorum/ModularMachinery-Community-Refoxed 的 example/ 目录

  机器序列 v1（4 台验证机）：
    T2.5 多方块·电弧合金炉  3×3×3  EIO 合金产线强化版（产出×2，无流体）
    T3   多方块·化学反应釜  3×3×3  EIO 液体材料（黑暗/阳光/火水/营养液，带流体口）
    T5   巨构·装配厂        3×10×3  全部星舰组件/飞船模块/火箭模块/模块套件/控制台 + ltxi装配机全部配方，产出×2，并行8
    T5   高功能·流体反应发电机 5宽×4高×3深  固体+液体发电，一次一种配方，功率克制版（更大机组规划中）

  超频机制（全部机器通用）：
    加工机器：能量口 1-4 个，逐口叠加（1口=基础速度，2口=2倍速，4口=8倍速）
    流体反应发电机：能量输出口固定 1 个（一次只跑一种配方，无并行）

  控制器造价（大机器贵很多）：
    合金炉：工作台（石板钢块+T1电路+基础电容）
    反应釜：工作台（石板钢块+T2电路+双层电容）
    装配厂/流体反应发电机：ltxi 装配机（钛面板×4+T3电路×2+机器核心+铌/octadic，1200t）

  文件：
    startup_scripts/mmcr_multiblock_machines.js   机器+超频Modifier注册（改动需重启）
    server_scripts/mmcr_multiblock_structures.js  结构定义（/reload 生效）
    server_scripts/mmcr_multiblock_recipes.js     机器配方+控制器配方（/reload 生效）
    assets/unboundmm/lang/                        简中/英文名

  外壳复用（零新贴图）：
    前期=ltxi:slatesteel_panel 石板钢面板；后期=ltxi:titanium_panel 白色钛面板（纯机身，无霓虹装饰）；
    控制器外观跟随外壳方块

  自定义方块（KubeJS 注册，kubejs 命名空间，需重启生效）：
    kubejs:fluid_reaction_core 流体反应内缸 —— 发电机芯体，内缸层整层 15 格；
      侧面=白框+双气缸纹理（unboundmm:block/fluid_reaction_core），
      顶/底面=白框+封闭金属壳板（unboundmm:block/fluid_reaction_core_top），均程序化绘制；
      配方（ltxi 装配机 1200t，一次产 4 个）：
        钛面板×4 + 气缸×3 + 点火发生器×1 + 铌锭×2 + 导线×8
    kubejs:cylinder 气缸 —— 内缸组装件；工作台：钛锭×4+铜管×1 → 2 个
      （图案 ' T ','TCT',' T '）
    kubejs:ignition_generator 点火发生器 —— 内缸点火件；工作台：
      导线×2+红石×2+基础电路×1+铜管×1 → 1 个（图案 ' W ','RCR',' P '）
      贴图：unboundmm:item/cylinder、unboundmm:item/ignition_generator（程序化绘制）
    kubejs:exhaust_vent 废气排放道 —— 单根烟囱口（发电机只需 1 个），无功能；
      六面=钛面板同款贴图，仅顶面换 kubejs/assets/unboundmm/textures/block/exhaust_vent_top.png
      （钛面板底图+中心黑孔，程序化绘制）；发电机工作时 recipeTick 行为每 4t
      向孔口上方喷 campfire_cosy_smoke 烟柱，待机不喷；配方：铜管×2+石板钢锭 → 1 个
    kubejs:assembly_machinery 装配机械 —— 装配厂内部芯体（塔内 1×1×8 竖井填 8 个）；
      上/下/北面 = 气缸贴图（同内缸侧面），东/南/西面 = 机械臂贴图（程序化绘制 mech_arm.png）
      配方（ltxi 装配机 1200t，非常昂贵，成本集中在机械臂）：
        机械臂×4 + 钛面板×4 + 铌锭×4 + 导线×16 → 1 个
    kubejs:mechanical_arm 机械臂 —— 装配机械核心件（高阶芯片+多个小零部件）；
      配方（ltxi 装配机 600t）：纳米核心处理器×1 + 钛齿轮×2 + 石板钢齿轮×2 + 铜管×4 + 导线×8 → 1 个
      贴图：unboundmm:item/mechanical_arm（程序化绘制）

  接口仓配方：MMCR 自带（物品总线/能量仓/流体仓分级齐全），无需另写
  注意：MMCR 是早期版本（0.1.x），升级后 KubeJS API 可能有小改，脚本需跟随调整

【MMCR 接口自由摆放 + 逐口超频（2026-11-22 18:30 改版）】

  结构改动（格雷式，用户定案）：
    边框位全部改为 wildcard 符号 H = 机身方块 或 任意接口（物品入/物品出/能量/流体）
    → 接口想放哪放哪，只要求满足最低数量（portRequirements），不再限制位置
    控制器位置固定：3×3×3 两台在后墙中排中央（最初定案布局，外露可点）；
    装配厂在底部后墙中央；发电机在顶面外缘中央
    化学反应釜补上了流体输出仓要求（原结构漏了，配方输出液体没有出口）

  超频机制改为逐口叠加（ModCapabilities 反编译确认 modifier 按匹配方块数逐个应用）：
    加工机器：每个能量输入仓 = duration×0.5 + 耗电×2 叠加一次
      1口=基础速度（配方表列数值即 1 口基准） / 2口=2倍速 / 3口=4倍速 / 4口=8倍速
    流体反应发电机：能量输出口固定 1 个，配方表列功率即实际功率（1口=32万FE/煤块）
    配方数值已重标定：tick_time×2、fe_per_tick÷2（总能耗/总发电量不变）

  流体反应发电机燃料效率分级（1口基准，2口=×2；功率克制版 2026-11-22）：
    固体：煤块 32万FE/块 < 硫磺30万FE/4个 < 烈焰棒 40万FE/根
    液体（1000mB=1桶）：
      T1 岩浆 10万FE/桶（垃圾燃料，浇岩浆管白嫖）
      T2 液态甲烷 14万FE/桶（月球甲烷冰）
      T2 火水 18万FE/桶（EIO 反应釜产物）
      T3 液态阳光 25万FE/桶（EIO 反应釜产物）
      ★航天级 液态珍珠 45万FE/桶（珍珠液化机）
      ★航天级 火箭燃料 60万FE/桶（本机最强，燃料灌装产线）
    冷却液、氦-3：留给后续更大号机组（用户定案，本机不用）

  接口清单（MMCR 自带，JEI 搜"接口"或"仓/总线"）：
    物品输入接口（普通总线）/ 物品输出接口（普通总线）
    能量输入接口（普通仓）（能量导管可直接连接，标准 FE，默认六面开放）
    能量输出接口（普通仓）/ 流体输入接口（普通仓）/ 流体输出接口（普通仓）
    注：MMCR 原版名字是"普通物品输入总线/普通能量输出仓"（没有"接口"二字，搜接口搜不到），
       已用 kubejs/assets/mmcr/lang/zh_cn.json 覆盖为"XX接口（普通仓）"，仍分 tiny→ultimate 8 级
    4 台机器用普通级即可，高级仓容量更大但非必需
    废气排放道：KubeJS 自定义方块（kubejs:exhaust_vent），纯装饰烟囱

  发电机结构 v5（5宽×4高×3深，2026-11-22 19:22 修正）：
    ⚠ MMCR pattern 坐标语义（BlockArray.Builder 源码实证）：
      每次 pattern() = 一个 z 轴切片；切片内每行 = 一层 y（第一行=最底层）；行内字符 = x
    底层=H（钛面板或接口）；内缸层=K（流体反应内缸或接口，整层 15 格）；
    顶盖层=H + 控制器在顶面外缘中央（外露可点开 GUI，不再被烟囱遮挡）；
    废气排放道×1 凸起在顶面中央（固定位置，向上排气，控制器后方一格）
    接口需求：物品输入总线×1 + 流体输入仓×1 + 能量输出仓×1，位置任意（格雷式）
    一次只跑一种配方（startup 脚本已去掉并行/多线程）

  装配厂结构 v2（3宽×10高×3深，2026-11-22 19:55 用户定案）：
    底 层(y0)=钛面板实心底座，控制器嵌在后墙底排中央（外露可点，最底层）
    塔身(y1-y8)=外壳 H 通配接口；内部 1×1×8 竖井整列填装配机械 K×8
    顶 盖(y9)=整面钛面板封顶
    接口需求：物品输入接口×1 + 物品输出接口×1 + 能量输入接口×1~4（位置任意）
    外壳/内芯都挂逐口超频 modifier（能量口 1-4 个 = 1~8 倍速）

  星舰/模块/套件配方改造（server_scripts/unbound_ship_assembly.js）：
    原本工作台配方的 113 种产出（飞船模块/星舰组件/火箭模块/空间站模块套件/控制台）
    → 自动转换为 ltxi 装配机配方（工作台版本移除），运行期读取 recipe.json 转换
    巨构·装配厂镜像上述全部配方 + ltxi 装配机原生 5 条配方，产出 ×2（用户定案"翻倍"）
    唯一 tag 配料 minecraft:wool → 映射 minecraft:white_wool
    impulse_tech_part 的氢流体需求 → 装配厂镜像写成 fluid tags:['c:hydrogen']，
    需要额外插流体输入接口才能跑（非强制）

  ════════ 2026-11-22 晚间更新 ════════

  船坞控制台配方移植（server_scripts/unbound_shipyard_port.js）：
    数据来源：unbound_pack.jar 内 assets/unbound/ships.json（船坞控制台建造材料表 nodes 原样移植，26/26 已核验）
    装配厂新增 26 个船型蓝图配方：材料=ship_frame/drive/cockpit/core+各船特色材料
    产物 = 星舰本体 unbound:ship_<船型>（如 ship_swift），只在巨构·装配厂，LT 小装配机不放
    每条 15 秒（tick_time=300）· 能量 192 FE/t · 产出 ×1（蓝图一次性学习物品不翻倍）
    船坞控制台自身的建造/拆解/升级功能不受影响

  电路基板材料链（startup_scripts/unbound_circuit_items.js + server_scripts/unbound_circuit_substrate.js）：
    树脂 resin ← 末影研磨机研磨任意原木（#minecraft:logs），60% 树脂 / 40% 木炭
    树脂基板 resin_board ← 树脂 ×4（工作台 2×2）
    电路基板 circuit_substrate ← 树脂基板×1 + 红石×2 + 金粒×2（工作台，产出 ×2）
    ltxi 基础电路 t1_circuit 配方改写：新增电路基板×1（装配厂镜像自动继承并 ×2）
    新物品贴图：assets/unboundmm/textures/item/{resin,resin_board,circuit_substrate}.png

  ════════ 板材辊压机（2026-11-22 晚） ════════

  新机器（startup_scripts/unbound_plate_roller.js + server_scripts/unbound_plate_roller.js）：
    多方块 2×2×2：控制器×1 + 辊压机机身外壳×4 + 接口×3
    接口：能量输入×1（固定，不可超频）+ 物品输入×1 + 物品输出×1，位置任意
    性能：一次只跑一种配方 / 8 秒 / 40 FE/t（基础阶级）
    配方：17 条板材压制，材料 = 工作台配方 ÷2（ceil），产出不变
      铜板(2铜→3) 铁板船壳(2铁→4) 磷青铜板 密封铅板 锇铱板 致密板 轨道板
      锚板 晶面板 熔渣板 绑扎板 菌帽板 陨坑板 成像板 聚合物板×2条
      树脂基板固体成型：树脂×2 → ×1（工作台是×4）
    外观：末影管道基础机器外壳配色（深灰绿+铆钉），控制器正面开窗+液压活塞压板
    贴图：assets/unboundmm/textures/block/plate_roller_{front,side,top,back,bottom}.png
    工作动画：controllerActiveOverlayTexture = plate_roller_active.png
      （16×64 竖排 4 帧 + .mcmeta：气缸固定、活塞杆伸缩、压板 抬起→下压→压到底(琥珀火花)→回程，
        frametime=3tick，frames=[0,1,2,1] 往返循环；覆盖层走方块图集，原生 mcmeta 动画）

  ════════ 2026-11-22 21:45 修正 ════════
  1) 星舰配方产物改为星舰本体：unbound:ship_<船型>（不再是 ship_blueprint+SHIP_FORM 组件）
     位置仅在巨构·装配厂（unboundmm:assembly_foundry 配方池），LT 小装配机无此批配方
  2) 板材辊压机控制器贴图修正（根因：MMCR 渲染机制）
     DynamicOverlayBakedModel.controllerTextures = TextureSet(
       base    = appearance.controllerTextureSource()  ← 机身六面基色只认 appearance
       overlay = [controllerSpec.frontTexture]         ← 仅正面用 frontTexture 叠层
     )
     → 已加 .appearance('kubejs:plate_roller_casing')；controllerSide/Top/BottomTexture 不参与渲染已移除
     工作动画覆盖层 plate_roller_active 改为 3 帧（消除 "Unused frames [3]" 警告）
  3) 板材辊压机控制器合成配方（此前缺失）：工作台 ['S S','WCP','S S']
     S=ltxi:slatesteel_block×4  W=unbound:wiring  C=ltxi:t1_circuit  P=enderio:basic_capacitor
     （基础阶级，门槛低于电弧合金炉）

  ════════ 2026-11-22 22:00 修正（挖掘等级 / 辊压机贴图 / 机壳配方） ════════
  1) 新增机器统一要求铁镐（徒手挖不掉、无掉落）
     startup_scripts/zz_unbound_machine_mining.js：BlockEvents.modification 把 9 个方块状态改成
       requiresTool=true + 硬度 5 + 抗爆 8
       （MMCR 控制器原版没开 requiresCorrectToolForDrops，KubeJS 方块默认也没开 → 徒手秒挖的根因）
     数据包标签同步：data/minecraft/tags/block/mineable/pickaxe.json
                    data/minecraft/tags/block/needs_iron_tool.json
     覆盖：mmcr 五个控制器 + kubejs:plate_roller_casing / fluid_reaction_core / exhaust_vent / assembly_machinery
  2) 辊压机控制器六面材质统一（第二轮，根因修正）
     resolveBase 优先用 overrideTexture，其次才读 machineBasicBlock 的逐面模型贴图；
     KubeJS 自建方块模型走第二条路会抛 NPE，被静默吞掉后回退 mmcr 默认浅色机壳 = 其他面发白的真因
     → 新增 .controllerBaseTexture('enderio:block/machine_side')：六面统一 EIO 基础机壳侧面
     → plate_roller_front.png 重绘：以 EIO machine_side 为底 + 液压活塞窗口（与工作动画覆盖层同坐标）
  3) 辊压机机身外壳改用「末影管道基础通用机器外壳」原版贴图
     kubejs:plate_roller_casing = enderio:block/machine_side（四面）/ machine_top（上）/ machine_bottom（下）
  4) 机壳补合成配方：石板钢锭×8 → 辊压机机身外壳×4（一台机需要 4 块）

  ════════ 2026-11-22 22:05 机壳改名+配方 ════════
  1) kubejs:plate_roller_casing 改名：辊压机机身外壳 → 基础机身外壳（Basic Machine Chassis）
     （方块 id 不变，仅改 lang，避免破坏已有结构识别/配方引用）
  2) 机壳配方改为：虚空框架×4（2×2）→ 基础机身外壳×2
     enderio:void_chassis（虚空框架，EIO 原版方块物品）

  ════════ 2026-11-22 22:45 SpacePloitation（ModJam 模组）整体汉化 ════════
  模组内容：钽矿链（粗钽/钽锭/钽板/钽块）+ 压缩机 + 行星模拟器（7x7x3 多方块）
  + 行星卡（地球/火星/金星/黑洞）+ 6 种输入输出总线 + 3 种升级
  1) assets/spaceploitation/lang/zh_cn.json（64 键全量：方块/物品/JEI/JADE/配置/提示）
  2) assets/portingdeadlibs/lang/zh_cn.json（6 键：多方块报错文本+流体容量提示）
  3) 指南书（GuideME）8 个页面全部汉化，直接覆盖 assets/spaceploitation/mj_guide/*.md
     （KubeJS 资源包 getMetadataSection 返回 null，无法声明语言集合，
      故不用 GuideME 的 _zh_cn/ 语言文件夹机制（会产生幽灵页面），直接覆盖原文）
     modpack-developers.md = 整合包开发者指南（自定义行星/升级/配方 + KubeJS 集成示例），
     爆改模组时直接照此文档用数据包/KubeJS 添加内容
  4) 已知残留（字节码确认硬编码 Component.literal，语言文件无法覆盖）：
     - 行星卡 tooltip 的 "Activated"/"Not Activated"（PlanetCardItem.class）
     - 升级面板 tooltip 的 "Time"/"Energy"/"Luck"（UpgradePanelWidget.class）
     → 后续爆改时可用 ASM/字节码修补或 mixin 替换为 translatable
  生效方式：F3+T 重载资源（lang+指南）；配方/内容另用数据包

  ════════ 2026-11-22 23:05 冥王星行星 + 矿物等级分配 + 虚空采矿机 ════════
  一、SpacePloitation 冥王星（JAM 模组钽矿专属星球）
  1) 新行星类型：data/spaceploitation/spaceploitation/planet_type/pluto.json
     绑定 Unbound 自带维度 unbound:pluto（地表 = unbound:pluto_bedrock / nitrogen_ice）
  2) 贴图：assets/minecraft/textures/item/planet_card/planets/pluto.png（16x16 卡片图标）
           assets/spaceploitation/textures/planet/pluto.png（512x512 投影球，心形氮冰）
  3) 钽链配方（server_scripts/unbound_planet_minerals.js）：
     pluto_bedrock×64 → 粗钽0.030 / 钽粒0.060 / 钽锭0.010
     nitrogen_ice×64  → 粗钽0.020 / 钽粒0.040
  二、未分配矿物按等级分配（同脚本）：地球=粗方铅矿(低) / 火星=粗钛铁矿+硫磺(中)
      / 金星=粗钛+粗铌(高) / 黑洞=四钛镍铁+锇铱+虚空碎屑+虚空碎片(终局)
  三、巨构·虚空采矿机（LT 时期，造价高昂）
  1) startup_scripts/unbound_void_miner.js：3 个结构方块（void_miner_casing 虚空机身外壳 /
     transfer_hose 传输软管 / pressure_pump 压力泵）+ unboundmm:void_miner 机器注册
     (allowModifiers 开超频；正面 window=钻头，controllerActiveOverlayTexture=4 帧旋转动画)
  2) server_scripts/unbound_void_miner.js：
     结构 3 宽×3 高×3 深（只填 11 格）：底层 3×3（中心=控制器），控制器正上方依次软管、压力泵
     接口：物品输入×1 + 物品输出×1 + 能量输入×1~2（位置任意）
     配方：tick_time 600 / 60 FE·t → 1 能量口实际 300t（15s）+120 FE/t，期望 12 个/轮 ≈ 50/分钟
           2 能量口 = duration×0.25 → 7.5s/轮 ≈ 100/分钟（超频翻倍）
     产出表 17 种：原版矿（铁铜金煤红石青金钻石绿宝石/石英荧石末影珍珠）
                  + 模组矿（粗方铅/粗钛铁/粗钛/粗铌/粗钽/虚空碎屑）各带 chance 概率
     配方：机身外壳=虚空框架×5+虚空碎屑×4→×2；软管=黏液球+铜管；压力泵=石板钢齿轮+铜管+T1电路
           控制器=ltxi 装配机 6 配料（钛面板×4+T3电路×2+机器核心MK2+虚空碎片×4+铌×2+导线×8）
  3) 挖掘等级同步：铁镐（zz_unbound_machine_mining.js + pickaxe/needs_iron_tool 标签）
  4) ⚠ 待验证：MMCR 物品输出 chance 字段（ItemOutput codec 确认支持，若 JEI/产出异常看日志）

  ──────────────────────────────────────────────────────
  【2026-11-22 晚 虚空采矿机改版：维度门控 + 控制器外置】
  一、配方拆分为 5 个星球配方（数据包 JSON，kubejs/data/unboundmm/recipe/）：
     void_miner_earth     地球·主世界（深暗之域生物群系除外）
                          = 铁/铜/金/煤/红石/青金石/钻石/绿宝石 + 粗方铅矿
     void_miner_mars      火星 unbound:mars = 粗钛铁矿 + 硫磺 (+金/虚空碎屑)
     void_miner_venus     金星 unbound:venus = 粗钛 + 粗铌 (+黑曜石/虚空碎屑)
     void_miner_pluto     冥王星 unbound:pluto = 粗钽 + 钽粒 + 钽锭 (+虚空碎屑)
     void_miner_blackhole 黑洞·深暗之域（主世界 deep_dark 生物群系）
                          = 四钛镍铁锭 + 锇铱锭 + 虚空碎片 + 虚空碎屑
     其他维度：无配方，机器不启动（严格维度门控）
  二、维度门控机制（startup_scripts/unbound_void_miner.js）：
     机器注册 recipeBehavior.beforeStart，按配方 ID 检查所在维度/生物群系，
     不匹配 ctx.cancel() —— MMCR 字节码实证：cancelled → PreparationResult.CANCELLED，
     机器视为无法启动。地球与黑洞同在主世界维度，靠 deep_dark 生物群系互斥区分。
  三、结构改为控制器外置：3 宽×3 高×4 深
     控制器贴在 3×3 基座外侧正前方（地面高度，不嵌进机身，钻头窗口朝外），
     基座中心正上方仍为传输软管 + 压力泵。
  四、JEI 配方页：现在显示 5 页（每星球一页），打开配方界面看到多页属正常。
  五、生效方式：结构/门控/TIPS 在 startup 脚本 → 需重启游戏；
     配方 JSON 属数据包 → /reload 可热载。

  ──────────────────────────────────────────────────────
  【2026-11-22 深夜 虚空采矿机结构朝向修正】
  · 问题：控制器单独占最前一格 → 凸出机身；且窗口朝内（对着机身）
  · 根因（0.1.8 字节码实证 BlockRotator.rotateSouthTo）：结构以「控制器正面朝南(+z)」
    为基准方向，pattern 切片 z 越大 = 越靠控制器窗口侧；机身放错侧 → 窗口被自己机身挡住
  · 修正：pattern 顺序翻转为 后排→中排(立柱)→前排(控制器居中)，控制器嵌在基座正面中央，
    与墙面齐平不凸出，窗口朝外；结构 3 宽×3 高×3 深
  · 立柱（传输软管+压力泵）仍在基座中心正上方；接口(H)可替换基座任意外壳

  ──────────────────────────────────────────────────────
  【2026-11-23 格雷式阶段架构：一锭开阶段 + 芯片作入门】
  一、审计结论：原来只有「芯片阶梯」（t1→t5），「锭开阶段」错位：
     · T1 电路要钛锭（登月材料）→ T1 阶段无法在地球起步
     · 铌（金星 T3）没当过门槛；钽（冥王星）完全没进芯片；深渊之锭无用途；t5 电路闲置
  二、改动后的阶梯（阶段锭 → 入门芯片 → 机器）：
     T1 石板钢锭   → T1 电路（石板钢×2，去钛）        → 辊压机/合金炉
     T2 钛锭       → T2 电路（钛×4 + T1 电路×1）       → 化学反应釜
     T3 铌锭       → T3 电路（铌×4 + 钛×2 + T2×1）     → 装配厂/流体发电机/虚空采矿机
     T4 托林合金锭 → T4 电路（托林合金×8 + T3×2）      → 机械臂
     T5 钽锭       → T5 电路（钽×8 + T4×2，首次启用）  → 待接
     T6 深渊之锭   → 湿件精神模拟处理单元（深渊之锭×4 + T5×1） → 新毕业机器（待建）
  三、新材料
     · kubejs:tholin_alloy_ingot 托林合金锭：托林琥珀×4 + 钛锭×4 → ×4（EIO 合金炉）
     · kubejs:abyss_ingot 深渊之锭：虚空碎片×4 + 四钛镍铁锭×2 + 锇铱锭×2 → ×1（装配机）
     · kubejs:abyss_circuit 湿件精神模拟处理单元（旧名 深渊处理核心）：T5 电路×1 + 深渊之锭×4 + 聚合物×16 + 红石×32 + 幽匿试剂×8（fabricating）
  四、文件
     · server_scripts/unbound_circuit_tiers.js（新建，T3/T4/T5/深渊芯片 + 两个阶段锭配方）
     · server_scripts/unbound_circuit_substrate.js（T1 电路去钛改石板钢）
     · server_scripts/recipes.js 2.14（T1 重放同步改石板钢；T2 加 T1 电路前置）
     · startup_scripts/unbound_abyss_materials.js（三个新物品注册）
     · assets/kubejs/textures/item/{tholin_alloy_ingot,abyss_circuit}.png（芯片为 8 帧白光扫描）
  五、生效：server 脚本 /reload；新物品与贴图需重启（startup + 资源）

  ──────────────────────────────────────────────────────
  【2026-11-23 高温加工反应炉：基础框架已落地】
  一、新增物品（startup_scripts/unbound_high_temp_reactor.js）
     耐热合金锭 heat_resist_alloy / 隔热棉 insulation_cotton / 隔热钳 tongs
     烫托林合金 hot_tholin_alloy / 烫钽锭 hot_tantalum_ingot / 烫深渊之锭 hot_abyss_ingot
     （烫锭 fireResistant + 8 帧热浪动画；手持/背包每秒 1 心烧伤，一手锭+一手钳免疫）
  二、新增方块（16）
     高温反应机壳 htr_casing / 加热腔核心 htr_core(发光15) / 高温排气口 htr_vent
     线圈 coil_mk1~5（暗色）+ coil_mk1_lit~5_lit（发光15）：结构槽 anyOf 接受两版，
     机器 idleEnd → 全部换发光版；idleStart → 换回暗色（server 不用额外状态表）
  三、机器 unboundmm:htr（控制器方块 mmcr:htr_controller）
     结构 4宽×4高×5深（80 格）：y1 线圈层 ×8、y2 加热腔核心 ×4、顶层后排排气口
     接口：物品入×1 + 物品出×1 + 能量入×1~2（位置任意）
     beforeStart：recipeId → 档位；结构线圈档位必须单一且等于配方档位；
                  MK3 起额外要求能量接口 ≥2（超频），否则取消
     serverTick：每 40t 在控制器位置播炉火轰鸣（结构内有亮线圈才算在运行）
  四、5 条配方（data/unboundmm/recipe/htr_*.json）
     htr_titanium  1200t 120FE/t  粗钛铁矿 → 钛锭×2          （MK1·普通）
     htr_niobium   1200t 120FE/t  粗铌     → 铌锭×2          （MK2·普通）
     htr_tholin    2400t 240FE/t  托林琥珀×4+钛×4 → 烫托林×4 （MK3·超频）
     htr_tantalum  2400t 280FE/t  粗钽     → 烫钽锭×2        （MK4·超频）
     htr_abyss     2400t 320FE/t  虚空碎片×4+四钛镍铁×2+锇铱×2 → 烫深渊×1（MK5·超频）
  五、基础配方（server_scripts/unbound_htr_framework.js）
     耐热合金：EIO合金炉 铁×2+铜×2+红砖×2+岩浆膏×4 → ×2
     隔热棉  ：化学反应釜 耐热合金×1+羊毛×4+硫磺×2 → ×8
     隔热钳  ：装配机 耐热合金×2+隔热棉×4+铜锭×2 → ×1
     线圈MK1 ：工作台 石板钢×4角 + 耐热合金×4边 + 隔热棉×1心
     线圈MK2~5：装配机（8当档新锭 + 耐热合金 + 隔热棉，MK4加octadic电容、MK5加托林/虚空碎片）
  六、待接（等新流体定稿）
     · 冷却液 + mmcr:fluid_input_hatch 流体口 + 超频配方流体需求（100mB/次）
     · 真空冷冻机（烫锭→正式锭 + 冷却液生产）
  七、生效：新物品/方块/机器注册 → 重启；配方 JSON → /reload

  ──────────────────────────────────────────────────────
  【2026-11-23 流体：冷却液 coolant 已注册（配方待定）】
  脚本：startup_scripts/unbound_fluids.js
    StartupEvent.registry('fluid') → event.create('coolant')
    · 自动附带：流体方块 kubejs:coolant + 桶 kubejs:coolant_bucket
    · 颜色 tint 0x53C7E8（冷青蓝），translucent 半透明
    · 物理：density 1200 / viscosity 2200 / temperature 250 / 不可造源 / 不灭火
    · 流动：slopeFindDistance 3、levelDecreasePerBlock 2、tickRate 15（比水粘）
  贴图：assets/kubejs/textures/fluid/coolant_still.png（8 帧 mcmeta，frametime 3）
        assets/kubejs/textures/fluid/coolant_flowing.png
        灰度基底 → 由 tint 上色（改色只动 tint 一处）
  语言：assets/kubejs/lang/{zh_cn,en_us}.json
        fluid.kubejs.coolant / block.kubejs.coolant / item.kubejs.coolant_bucket
  新增其他流体：复制 event.create('xxx') 模板 + 两张灰度贴图 + 三条 lang
  待接（等配方敲定）：
    · HTR 超频档 流体需求：MMCR 配方 requirement 类型 mmcr:fluid
      （FluidRequirement 字段 io / fluid / amount / stack / chance / tags / consumeChance）
    · 真空冷冻机（烫锭→正式锭，耗冷却液 / 或产冷却液）
  生效：流体注册属 startup → 重启游戏

  【2026-11-23 定案：冷却液一分为二】
  · 本体 unbound:coolant = 载具/下潜钟/地渊舰燃料（本体机制，不动）
  · kubejs:industrial_coolant = 工业冷却液（HTR 超频档、真空冷冻机消耗）
    已从 coolant 改名（流体/桶/贴图/lang 同步改）
  · 合成方向（配方待敲定）：本体冷却液（unbound:coolant，可取桶）为工业冷却液原料之一
  · 生效：重启游戏（startup 注册）

  ──────────────────────────────────────────────────────
  【2026-11-23 真空冷冻机：已落地】
  机器 unboundmm:vacuum_freezer（startup_scripts/unbound_vacuum_freezer.js）
    · 结构 3×3×3 封闭盒（同化学釜）：机壳 kubejs:freezer_casing，控制器嵌后墙中排
    · 接口：物品入×1 + 物品出×1 + 流体入×1 + 能量入×1~4，位置任意
    · 控制器方块 mmcr:vacuum_freezer_controller（MMCR 自动注册）
    · 工作时观察窗发光（freezer_front_active）
  5 条配方（data/unboundmm/recipe/，/reload 生效）
    freeze_tholin    烫托林合金 + 工业冷却液50mB → 托林合金锭   120FE/t 400t
    freeze_tantalum  烫钽锭 + 工业冷却液75mB → 钽锭(spaceploitation) 120FE/t 400t
    freeze_abyss     烫深渊之锭 + 工业冷却液100mB → 深渊之锭    160FE/t 800t
    coolant_industrial        本体冷却液500mB + 冰×2 → 工业冷却液2000mB   120FE/t 600t
    coolant_bucket_industrial 冷却液桶 + 冰×4 → 工业冷却液2000mB + 空桶  120FE/t 600t
  流体需求格式（实证）：{"type":"minecraft:fluid","io":"input",
    "fluid":{"type":"neoforge:fluid","fluid":"<id>"},"amount":mB}
    流体输出用 "stack":{"id":"<id>","amount":mB}
  控制器合成（server_scripts/unbound_vacuum_freezer.js，/reload 生效）
    工作台：石板钢块×4角 + 浮冰(中上) + 双层电容 + T2电路 + 铜管 + 线圈
  铁则：不删本体任何机器用途（EIO 托林/装配机深渊配方全部保留）
  生效：机器/方块注册 → 重启；配方/控制器合成 → /reload

  ──────────────────────────────────────────────────────
  【2026-11-23 10:20 修复：JEI 结构预览 / 中文名 / 流体配方】
  三个问题的根因与修复：
  1. JEI 看不到多方块摆放结构
     根因：MMCR 的 JEI 结构预览来自「精确 pattern 定义」，此前自建机器
       全靠「成型一次后动态学习」，新机器没成型过就没预览
     修复：新增 server_scripts/unbound_machine_structures.js（MMCREvents.server，
       /reload 热重载）—— 真空冷冻机 3×3×3 + 高温炉 4×4×5 精确 pattern，
       JEI 直接显示摆放结构与材料清单
     方向语义（BlockArray.Builder 反编译实证）：切片内第一行=底层，
       切片沿 z 排列，最后一片=控制器所在面
  2. 高温炉没中文名（GUI/JEI 都没有）
     根因：HTR 漏了三个语言键（冷冻机加了、HTR 没加）：
       block.mmcr.htr_controller / item.mmcr.htr_controller / recipe_pool.unboundmm.htr
     修复：已补 zh+en；JEI 配方类目名也用 recipe_pool 键
  3. 冷冻机配方在 JEI 消失
     根因：流体成分 type ID 写错——注册表里是 neoforge:single/tag/empty/
       compound（NeoForgeMod DeferredRegister 实证），不存在 neoforge:fluid
     修复：4 个配方 JSON（freeze_tholin/tantalum/abyss + coolant_industrial）
       全部改为 {"type":"neoforge:single","fluid":"<id>"}
  生效：结构脚本与配方 JSON → /reload；语言键 → 重启（或资源包重载）
  遗留观察项：日志有一条 industrial_coolant 贴图 atlas 警告（同类警告
    spaceploitation 也有，可能是良性）；进游戏看流体如果紫黑棋盘格再报我
