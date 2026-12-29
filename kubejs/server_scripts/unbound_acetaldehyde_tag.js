// ============================================================
// 乙醛（IE 流体）· 解除 IE「气体」标记（server，/reload 或重启生效）  2026-12-26
// ============================================================
// 背景：玩家反馈「乙醛用 IE 木桶存不了（提示此容器无法盛装气体），
//   而 IE 精炼厂本来只吃流体」。
//
// 原因：IE 在 jar 内把 immersiveengineering:acetaldehyde 放进了 c:gaseous 标签
//   （data/c/tags/fluid/gaseous.json），IE 木桶（WoodenBarrelBlockEntity）据此
//   拒绝盛装 → IE 原版管道从木桶取液这条路走不通；但精炼厂本身不做气体限制，
//   乙醛作为普通流体进精炼厂完全正常。
//
// 处理：把乙醛从 c:gaseous 移除，让它回到普通流体身份：
//   · IE 木桶可以正常存乙醛，可配合 IE 流体泵/IE 管道按玩家原有习惯周转；
//   · IE 喷火器/炮塔按「气体」判定的特殊效果对乙醛不再生效（唯一可见副作用）。
// 本包其它脚本/配方均未使用 c:gaseous，无其它影响。
// 若不想改动 IE 设定：删掉本文件（或注释掉 event.remove 这一行）即可恢复。
// ============================================================

ServerEvents.tags('fluid', event => {
	event.remove('c:gaseous', 'immersiveengineering:acetaldehyde')
	console.info('[乙醛] 已从 c:gaseous 移除 immersiveengineering:acetaldehyde（IE 木桶可存乙醛）')
})
