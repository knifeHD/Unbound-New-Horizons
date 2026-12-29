// 2026-12-27 用户要求：开局不再发放「UNBOUND 星辰日志 / MODJAM 手册 / ABYSSIA 手册」三本手册。
// 发放源头已在 Java 侧（NoStarterBookUnboundMixin / NoStarterBookSpaceploitationMixin /
// NoStarterBookAbyssiaMixin）拦掉；本脚本兜底：登录时 + 每 20 tick 清掉老存档/其它途径拿到的存量。
// 注意：只清这三本，匠魂和林业手册不动。
var NH_STARTER_BOOK_IDS = [
	'unbound:star_journal',
	'spaceploitation:guide',
	'abyssia:abyss_guide_book'
]

function nhHasStarterBook(p) {
	try {
		var inv = p.inventory.items
		for (var i = 0; i < inv.size(); i++) {
			var st = inv.get(i)
			if (!st.isEmpty() && NH_STARTER_BOOK_IDS.indexOf(String(st.id)) >= 0) return true
		}
	} catch (err) { }
	return false
}

function nhClearStarterBooks(p) {
	if (!p) return
	if (!nhHasStarterBook(p)) return
	var name = String(p.username)
	for (var i = 0; i < NH_STARTER_BOOK_IDS.length; i++) {
		try { p.level.runCommandSilent('clear ' + name + ' ' + NH_STARTER_BOOK_IDS[i]) } catch (err) { }
	}
}

PlayerEvents.loggedIn(event => {
	try { nhClearStarterBooks(event.player) } catch (err) { }
})

var nhBookTick = 0
PlayerEvents.tick(event => {
	nhBookTick++
	if (nhBookTick % 20 !== 0) return
	try { nhClearStarterBooks(event.player) } catch (err) { }
})
