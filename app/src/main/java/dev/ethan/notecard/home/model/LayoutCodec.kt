package dev.ethan.notecard.home.model

/**
 * The layout file (and the export file, which is the same thing): JSON, versioned, readable.
 * It only ever holds app and shortcut names and positions, never anything from a card.
 *
 *   {"format":"notecard-home-layout","v":1,"cols":4,"rows":5,"pages":2,"next":9,
 *    "grid":[{"p":0,"x":0,"y":0,"w":1,"h":1,"item":{...}}],
 *    "dock":[null,{...},null,null]}
 *
 *   item: {"t":"app","id":1,"pkg":"…","cls":"…","user":0,"label":"…"}
 *         {"t":"shortcut","id":2,"pkg":"…","sid":"…","user":0,"label":"…"}
 *         {"t":"folder","id":3,"name":"…","items":[…]}
 *         {"t":"widget","id":4,"wid":17,"provider":"pkg/cls"}   (on the grid only; w and h are its size)
 *
 * Reading is forgiving: items of a type it doesn't know (from a newer version) are skipped, and
 * whatever it reads is repaired (see HomeLayout.repair) so it's always a valid layout.
 */
object LayoutCodec {
    const val FORMAT = "notecard-home-layout"
    const val VERSION = 1L

    class BadLayout(msg: String) : IllegalArgumentException(msg)

    fun encode(l: HomeLayout): String = MiniJson.write(linkedMapOf(
        "format" to FORMAT,
        "v" to VERSION,
        "cols" to l.cols,
        "rows" to l.rows,
        "pages" to l.pages,
        "next" to l.nextId,
        "grid" to l.grid.sortedWith(compareBy({ it.page }, { it.y }, { it.x })).map {
            linkedMapOf("p" to it.page, "x" to it.x, "y" to it.y, "w" to it.w, "h" to it.h, "item" to item(it.item))
        },
        "dock" to l.dock.map { it?.let(::item) }
    ))

    private fun item(i: Item): Map<String, Any?> = when (i) {
        is AppItem -> linkedMapOf("t" to "app", "id" to i.id, "pkg" to i.app.pkg, "cls" to i.app.cls, "user" to i.app.user, "label" to i.label)
        is ShortcutItem -> linkedMapOf("t" to "shortcut", "id" to i.id, "pkg" to i.pkg, "sid" to i.shortcutId, "user" to i.user, "label" to i.label)
        is FolderItem -> linkedMapOf("t" to "folder", "id" to i.id, "name" to i.name, "items" to i.items.map(::item))
        is WidgetItem -> linkedMapOf("t" to "widget", "id" to i.id, "wid" to i.widgetId, "provider" to i.provider)
    }

    /** Reads a layout. Throws [BadLayout] if the text isn't a NoteCard Home layout at all. */
    fun decode(text: String): HomeLayout {
        val root = try { MiniJson.parse(text) } catch (e: MiniJson.Error) { throw BadLayout("Not valid JSON: ${e.message}") }
        if (root !is Map<*, *> || root["format"] != FORMAT) throw BadLayout("Not a NoteCard Home layout")
        val v = (root["v"] as? Number)?.toLong() ?: throw BadLayout("No version")
        if (v < 1) throw BadLayout("Unknown version $v")
        val cols = int(root["cols"], 4).coerceIn(1, 12)
        val rows = int(root["rows"], 5).coerceIn(1, 12)
        val dockIn = root["dock"] as? List<*> ?: emptyList<Any?>()
        val l = HomeLayout(cols, rows, 4)
        var maxPage = 0
        (root["grid"] as? List<*>)?.forEach { e ->
            val m = e as? Map<*, *> ?: return@forEach
            val it = readItem(m["item"]) ?: return@forEach
            val p = Placed(it, int(m["p"], 0), int(m["x"], -1), int(m["y"], -1), int(m["w"], 1), int(m["h"], 1))
            maxPage = maxOf(maxPage, p.page)
            l.grid.add(p)
        }
        for (i in 0 until minOf(dockIn.size, l.dockSize)) l.dock[i] = readItem(dockIn[i])
        l.restore(maxOf(int(root["pages"], 1), maxPage + 1).coerceAtMost(64), (root["next"] as? Number)?.toLong() ?: 1L)
        l.repair()
        l.compact()
        return l
    }

    private fun readItem(x: Any?, depth: Int = 0): Item? {
        val m = x as? Map<*, *> ?: return null
        val id = (m["id"] as? Number)?.toLong() ?: return null
        return when (m["t"]) {
            "app" -> {
                val pkg = m["pkg"] as? String ?: return null
                val cls = m["cls"] as? String ?: return null
                if (pkg.isBlank() || cls.isBlank()) return null
                AppItem(id, AppRef(pkg, cls, (m["user"] as? Number)?.toLong() ?: 0L), (m["label"] as? String)?.takeIf { it.isNotBlank() })
            }
            "shortcut" -> {
                val pkg = m["pkg"] as? String ?: return null
                val sid = m["sid"] as? String ?: return null
                ShortcutItem(id, pkg, sid, (m["user"] as? Number)?.toLong() ?: 0L, m["label"] as? String ?: "")
            }
            "widget" -> {
                if (depth > 0) return null
                val wid = (m["wid"] as? Number)?.toInt() ?: return null
                val prov = m["provider"] as? String ?: return null
                if (!prov.contains('/')) return null
                WidgetItem(id, wid, prov)
            }
            "folder" -> {
                if (depth > 0) return null
                val items = (m["items"] as? List<*>)?.mapNotNull { readItem(it, depth + 1) } ?: return null
                FolderItem(id, m["name"] as? String ?: "", items.toMutableList())
            }
            else -> null
        }
    }

    private fun int(x: Any?, def: Int): Int = (x as? Number)?.toLong()?.coerceIn(-1000L, 1000L)?.toInt() ?: def
}
