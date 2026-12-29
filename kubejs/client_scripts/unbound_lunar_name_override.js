// ============================================================
// unbound_lunar_name_override.js  (2026-12-19)
//   强制覆盖登月火箭两个零件的显示名。
//
//   根因：这两个方块是 UNBOUND 主 jar 内嵌的
//   META-INF/jarjar/unbound_pack.jar 提供的，其自带
//   assets/unbound/lang/{zh_cn,en_us}.json，优先级高于
//   kubejs/assets/unbound/lang/ 里的同名条目，导致改 lang 文件不生效。
//
//   解决：ClientEvents.lang + event.add（支持覆盖已存在的 key）。
//   KubeJS 的 lang 由 Virtual Resource Pack [Last] 提供，排在最后，可盖过 jar。
//
//   生效：F3+T 重载资源包（客户端脚本改动必须 F3+T，/reload 不吃）。
// ============================================================

ClientEvents.lang('zh_cn', event => {
	// 基础引擎支架（原「登月火箭燃烧室」，jar 内叫「引擎支架」）
	event.add('block.unbound.lunar_chamber', '登月火箭基础引擎支架')
	// 一级引擎（原「登月火箭喷口」）
	event.add('block.unbound.lunar_nozzle', '登月火箭一级引擎')
	// 物品形式兜底（BlockItem 一般用 block key，但显式加上更保险）
	event.add('item.unbound.lunar_chamber', '登月火箭基础引擎支架')
	event.add('item.unbound.lunar_nozzle', '登月火箭一级引擎')
})

ClientEvents.lang('en_us', event => {
	event.add('block.unbound.lunar_chamber', 'Lunar Basic Engine Mount')
	event.add('block.unbound.lunar_nozzle', 'Lunar First-Stage Engine')
	event.add('item.unbound.lunar_chamber', 'Lunar Basic Engine Mount')
	event.add('item.unbound.lunar_nozzle', 'Lunar First-Stage Engine')
})
