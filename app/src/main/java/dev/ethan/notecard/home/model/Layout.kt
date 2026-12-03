package dev.ethan.notecard.home.model

/*
 * The home screen as data: pages of a cols x rows grid, a dock, and folders. Pure Kotlin (no
 * Android) so every rule here is unit tested (HomeLayoutTest).
 *
 * Rules that always hold after any public call:
 *  - every item has a unique id;
 *  - grid items sit inside the grid and never overlap;
 *  - a folder holds apps and shortcuts only (no folders in folders) and at least two of them:
 *    taking the second-to-last one out turns the folder back into the one that's left.
 *
 * Calls that move things either do all of it or none of it: they work on a copy and only keep the
 * copy if every step succeeded, so a failed drop can never lose an icon. That means the Item
 * objects are new after every change: keep ids, not Items, and look them up again with item(id).
 */

/** One launcher activity for one user profile. [user] is the profile's serial number (0 = you). */
data class AppRef(val pkg: String, val cls: String, val user: Long = 0L) {
    val key: String get() = "$pkg/$cls/$user"
}

sealed class Item {
    abstract val id: Long
    abstract fun copy(): Item
}

/** An app icon. [label] is your own name for it, or null for the app's name. */
class AppItem(override val id: Long, val app: AppRef, var label: String? = null) : Item() {
    override fun copy() = AppItem(id, app, label)
}

/** A pinned shortcut (for example a page an app added to the home screen). */
class ShortcutItem(override val id: Long, val pkg: String, val shortcutId: String, val user: Long, var label: String) : Item() {
    override fun copy() = ShortcutItem(id, pkg, shortcutId, user, label)
}

/** A widget: [widgetId] is Android's app widget id, [provider] its "package/class". Widgets sit
 *  on the grid only (never in the dock or a folder) and can span several cells. */
class WidgetItem(override val id: Long, val widgetId: Int, val provider: String) : Item() {
    override fun copy() = WidgetItem(id, widgetId, provider)
    val pkg: String get() = provider.substringBefore('/')
}

/** A folder. [name] can be empty (an unnamed folder, as on the Pixel). */
class FolderItem(override val id: Long, var name: String, val items: MutableList<Item>) : Item() {
    override fun copy() = FolderItem(id, name, items.mapTo(ArrayList()) { it.copy() })
}

/** Where an item sits on the grid. Widgets use w and h; icons are 1x1. */
class Placed(val item: Item, var page: Int, var x: Int, var y: Int, var w: Int = 1, var h: Int = 1) {
    fun copy() = Placed(item.copy(), page, x, y, w, h)
    fun covers(p: Int, cx: Int, cy: Int) = p == page && cx >= x && cx < x + w && cy >= y && cy < y + h
}

sealed class Where {
    data class Grid(val page: Int, val x: Int, val y: Int) : Where()
    data class Dock(val slot: Int) : Where()
    data class InFolder(val folderId: Long, val index: Int) : Where()
}

class HomeLayout(val cols: Int = 4, val rows: Int = 5, val dockSize: Int = 4) {
    init { require(cols in 1..12 && rows in 1..12 && dockSize in 0..8) }

    var pages: Int = 1
        private set
    val grid: MutableList<Placed> = ArrayList()
    val dock: Array<Item?> = arrayOfNulls(dockSize)
    var nextId: Long = 1L
        private set

    fun newId(): Long = nextId++

    // ------------------------------------------------------------------ looking things up

    fun at(page: Int, x: Int, y: Int): Placed? = grid.firstOrNull { it.covers(page, x, y) }

    /** True if a w x h block at (x, y) on [page] is inside the grid and free (ignoring item [ignore]). */
    fun fits(page: Int, x: Int, y: Int, w: Int = 1, h: Int = 1, ignore: Long? = null): Boolean {
        if (page < 0 || x < 0 || y < 0 || w < 1 || h < 1 || x + w > cols || y + h > rows) return false
        return grid.none { p ->
            p.item.id != ignore && p.page == page &&
                p.x < x + w && x < p.x + p.w && p.y < y + h && y < p.y + p.h
        }
    }

    /** The first free w x h spot, searching from [fromPage] on and then the earlier pages. A page
     *  number equal to [pages] means "a new page at the end". */
    fun firstFree(w: Int = 1, h: Int = 1, fromPage: Int = 0): Where.Grid {
        val order = (fromPage.coerceIn(0, pages - 1) until pages) + (0 until fromPage.coerceIn(0, pages))
        for (p in order) for (y in 0..rows - h) for (x in 0..cols - w) if (fits(p, x, y, w, h)) return Where.Grid(p, x, y)
        return Where.Grid(pages, 0, 0)
    }

    fun where(id: Long): Where? {
        grid.firstOrNull { it.item.id == id }?.let { return Where.Grid(it.page, it.x, it.y) }
        dock.indexOfFirst { it?.id == id }.takeIf { it >= 0 }?.let { return Where.Dock(it) }
        for (f in folders()) f.items.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { return Where.InFolder(f.id, it) }
        return null
    }

    fun item(id: Long): Item? {
        grid.firstOrNull { it.item.id == id }?.let { return it.item }
        dock.firstOrNull { it?.id == id }?.let { return it }
        for (f in folders()) f.items.firstOrNull { it.id == id }?.let { return it }
        return null
    }

    fun placed(id: Long): Placed? = grid.firstOrNull { it.item.id == id }

    /** Every folder, on the grid and in the dock. */
    fun folders(): List<FolderItem> = (grid.map { it.item } + dock.filterNotNull()).filterIsInstance<FolderItem>()

    /** Every item anywhere, folders' contents included (folders themselves too). */
    fun everything(): List<Item> {
        val top = grid.map { it.item } + dock.filterNotNull()
        return top + top.filterIsInstance<FolderItem>().flatMap { it.items }
    }

    fun contains(app: AppRef): Boolean = everything().any { it is AppItem && it.app == app }

    fun pageItems(page: Int): List<Placed> = grid.filter { it.page == page }

    fun isEmpty(): Boolean = grid.isEmpty() && dock.all { it == null }

    // ------------------------------------------------------------------ adding

    /** Adds an app at the first free spot from [fromPage] (a new page if every page is full). */
    fun addApp(app: AppRef, fromPage: Int = 0, label: String? = null): AppItem {
        val it = AppItem(newId(), app, label)
        val spot = firstFree(1, 1, fromPage)
        put(it, spot.page, spot.x, spot.y)
        return it
    }

    /** Adds a pinned shortcut at the first free spot. */
    fun addShortcut(pkg: String, shortcutId: String, user: Long, label: String, fromPage: Int = 0): ShortcutItem {
        val it = ShortcutItem(newId(), pkg, shortcutId, user, label)
        val spot = firstFree(1, 1, fromPage)
        put(it, spot.page, spot.x, spot.y)
        return it
    }

    /** Adds a widget of w x h cells at the first spot it fits, from [fromPage] on. */
    fun addWidget(widgetId: Int, provider: String, w: Int, h: Int, fromPage: Int = 0): WidgetItem {
        val cw = w.coerceIn(1, cols); val ch = h.coerceIn(1, rows)
        val it = WidgetItem(newId(), widgetId, provider)
        val spot = firstFree(cw, ch, fromPage)
        put(it, spot.page, spot.x, spot.y, cw, ch)
        return it
    }

    /** Resizes a grid item in place (its top-left corner stays). False if it wouldn't fit. */
    fun resize(id: Long, w: Int, h: Int): Boolean {
        val p = placed(id) ?: return false
        if (!fits(p.page, p.x, p.y, w, h, ignore = id)) return false
        p.w = w; p.h = h
        return true
    }

    /** Every widget in the layout. */
    fun widgets(): List<WidgetItem> = grid.mapNotNull { it.item as? WidgetItem }

    /** Puts a new item (not already in the layout) on the grid. False if the spot isn't free. */
    fun place(item: Item, page: Int, x: Int, y: Int, w: Int = 1, h: Int = 1): Boolean {
        if (item(item.id) != null || page > pages || !fits(page, x, y, w, h)) return false
        if (item.id >= nextId) nextId = item.id + 1
        put(item, page, x, y, w, h)
        return true
    }

    /** Puts a new item in an empty dock slot. */
    fun placeInDock(item: Item, slot: Int): Boolean {
        if (item is WidgetItem || item(item.id) != null || slot !in dock.indices || dock[slot] != null) return false
        if (item.id >= nextId) nextId = item.id + 1
        dock[slot] = item
        return true
    }

    private fun put(item: Item, page: Int, x: Int, y: Int, w: Int = 1, h: Int = 1) {
        if (page >= pages) pages = page + 1
        grid.add(Placed(item, page, x, y, w, h))
    }

    // ------------------------------------------------------------------ moving (all or nothing)

    /** Moves an item (from the grid, the dock or a folder) to a grid spot. [page] may be [pages]
     *  to start a new page. Fails if the spot is taken by something else. */
    fun moveToGrid(id: Long, page: Int, x: Int, y: Int): Boolean = tx {
        if (page < 0 || page > pages) return@tx false
        val old = placed(id)
        val w = old?.w ?: 1
        val h = old?.h ?: 1
        val item = detach(id) ?: return@tx false
        if (!fits(page, x, y, w, h)) return@tx false
        put(item, page, x, y, w, h)
        true
    }

    /** Moves an item into an empty dock slot. Big items (widgets) can't go in the dock. */
    fun moveToDock(id: Long, slot: Int): Boolean = tx {
        if (slot !in dock.indices) return@tx false
        val old = placed(id)
        if (old != null && (old.w > 1 || old.h > 1)) return@tx false
        if (item(id) is WidgetItem) return@tx false
        val item = detach(id) ?: return@tx false
        if (dock[slot] != null) return@tx false
        dock[slot] = item
        true
    }

    /** Drops item [id] onto item [targetId]: onto a folder it goes in; onto an app or shortcut the
     *  two become a new folder where the target was. Folders can't go into folders. */
    fun dropOnto(id: Long, targetId: Long, folderName: String = ""): Boolean = tx {
        if (id == targetId) return@tx false
        val dragged = item(id) ?: return@tx false
        if (dragged is FolderItem || dragged is WidgetItem) return@tx false
        if (placed(id)?.let { it.w > 1 || it.h > 1 } == true) return@tx false
        val before = item(targetId) ?: return@tx false
        if (before is WidgetItem) return@tx false
        if (before is FolderItem && before.items.any { it.id == id }) return@tx false
        detach(id) ?: return@tx false
        when (val target = item(targetId)) {
            null -> false
            is FolderItem -> { target.items.add(dragged); true }
            else -> {
                if (where(targetId) is Where.InFolder) return@tx false
                val folder = FolderItem(newId(), folderName, mutableListOf(target, dragged))
                replace(targetId, folder)
            }
        }
    }

    /** Drops a new item (say, an app dragged in from the drawer) onto [targetId], the same way
     *  [dropOnto] does for an item that's already on the home screen. */
    fun addOnto(item: Item, targetId: Long, folderName: String = ""): Boolean = tx {
        if (item is FolderItem || item is WidgetItem || item(item.id) != null) return@tx false
        if (item.id >= nextId) nextId = item.id + 1
        when (val target = item(targetId)) {
            null, is WidgetItem -> false
            is FolderItem -> { target.items.add(item); true }
            else -> {
                if (where(targetId) is Where.InFolder) return@tx false
                replace(targetId, FolderItem(newId(), folderName, mutableListOf(target, item)))
            }
        }
    }

    /** Moves an item to position [index] inside its own folder. */
    fun reorderInFolder(id: Long, index: Int): Boolean = tx {
        val w = where(id) as? Where.InFolder ?: return@tx false
        val f = item(w.folderId) as FolderItem
        val it = f.items.removeAt(w.index)
        f.items.add(index.coerceIn(0, f.items.size), it)
        true
    }

    /** Takes an item off the home screen (it stays installed, of course). */
    fun remove(id: Long): Boolean = tx { detach(id) != null }

    /** Removes every icon and shortcut of an uninstalled package (for one profile). Returns how many. */
    fun removePackage(pkg: String, user: Long): Int {
        val ids = everything().filter {
            (it is AppItem && it.app.pkg == pkg && it.app.user == user) || (it is ShortcutItem && it.pkg == pkg && it.user == user) ||
                (it is WidgetItem && it.pkg == pkg && user == 0L)
        }.map { it.id }
        var n = 0
        for (id in ids) if (remove(id)) n++
        return n
    }

    /** Removes pinned shortcuts that no longer exist. */
    fun removeShortcut(pkg: String, shortcutId: String, user: Long): Boolean {
        val id = everything().firstOrNull { it is ShortcutItem && it.pkg == pkg && it.shortcutId == shortcutId && it.user == user }?.id ?: return false
        return remove(id)
    }

    /** Renames an app (null or blank: back to the app's own name), a shortcut or a folder. */
    fun rename(id: Long, name: String?): Boolean {
        val n = name?.trim()?.take(40)
        when (val it = item(id)) {
            is AppItem -> it.label = n?.takeIf { s -> s.isNotEmpty() }
            is ShortcutItem -> { if (n.isNullOrEmpty()) return false; it.label = n }
            is FolderItem -> it.name = n ?: ""
            is WidgetItem, null -> return false
        }
        return true
    }

    /** Drops empty pages (the ones after them move up), keeping at least one. */
    fun compact() {
        val used = grid.map { it.page }.toSortedSet()
        if (used.isEmpty()) { pages = 1; return }
        val remap = HashMap<Int, Int>()
        used.forEachIndexed { i, p -> remap[p] = i }
        for (p in grid) p.page = remap.getValue(p.page)
        pages = used.size
    }

    /** Makes a broken layout valid again: drops duplicates, moves overlapping or out-of-bounds
     *  items to free spots, and fixes folders with fewer than two items. Returns what it changed. */
    fun repair(): Int {
        var fixes = 0
        val seen = HashSet<Long>()
        // Folders: no nested folders, no duplicate ids inside.
        fun cleanFolder(f: FolderItem) {
            val it = f.items.iterator()
            while (it.hasNext()) {
                val x = it.next()
                if (x is FolderItem || x is WidgetItem || !seen.add(x.id)) { it.remove(); fixes++ }
            }
        }
        // Dock first (it's the most visible), then the grid in reading order.
        for (i in dock.indices) {
            val d = dock[i] ?: continue
            if (d is WidgetItem || !seen.add(d.id)) { dock[i] = null; fixes++; continue }
            if (d is FolderItem) cleanFolder(d)
        }
        val keep = ArrayList<Placed>()
        val misplaced = ArrayList<Placed>()
        for (p in grid.sortedWith(compareBy({ it.page }, { it.y }, { it.x }))) {
            if (!seen.add(p.item.id)) { fixes++; continue }
            if (p.item is FolderItem) cleanFolder(p.item)
            val inBounds = p.page >= 0 && p.x >= 0 && p.y >= 0 && p.w >= 1 && p.h >= 1 && p.x + p.w <= cols && p.y + p.h <= rows
            val overlaps = keep.any { k -> k.page == p.page && k.x < p.x + p.w && p.x < k.x + k.w && k.y < p.y + p.h && p.y < k.y + k.h }
            if (inBounds && !overlaps) keep.add(p) else misplaced.add(p)
        }
        grid.clear(); grid.addAll(keep)
        pages = maxOf(1, (keep.maxOfOrNull { it.page } ?: 0) + 1)
        for (p in misplaced) {
            fixes++
            val w = p.w.coerceIn(1, cols); val h = p.h.coerceIn(1, rows)
            val spot = firstFree(w, h, p.page.coerceAtLeast(0))
            put(p.item, spot.page, spot.x, spot.y, w, h)
        }
        // Folders with fewer than two things in them.
        for (f in folders()) if (f.items.size < 2) { fixes++; unwrap(f) }
        val maxId = everything().maxOfOrNull { it.id } ?: 0L
        if (nextId <= maxId) { nextId = maxId + 1; fixes++ }
        return fixes
    }

    // ------------------------------------------------------------------ internals

    /** Takes an item out of wherever it is and returns it (null if it isn't anywhere). Leaves a
     *  folder with one item as just that item, and removes an emptied folder. */
    private fun detach(id: Long): Item? {
        grid.indexOfFirst { it.item.id == id }.takeIf { it >= 0 }?.let { return grid.removeAt(it).item }
        dock.indexOfFirst { it?.id == id }.takeIf { it >= 0 }?.let { val x = dock[it]; dock[it] = null; return x }
        for (f in folders()) {
            val i = f.items.indexOfFirst { it.id == id }
            if (i >= 0) {
                val x = f.items.removeAt(i)
                if (f.items.size < 2) unwrap(f)
                return x
            }
        }
        return null
    }

    /** Replaces a folder with its only item (or nothing, if empty), in the same spot. */
    private fun unwrap(f: FolderItem) {
        val only = f.items.singleOrNull()
        if (only == null && f.items.isNotEmpty()) return
        if (only == null) { detachTop(f.id); return }
        replace(f.id, only)
    }

    private fun detachTop(id: Long) {
        grid.removeAll { it.item.id == id }
        for (i in dock.indices) if (dock[i]?.id == id) dock[i] = null
    }

    /** Swaps the top-level item [id] (on the grid or in the dock) for [with], in the same spot. */
    private fun replace(id: Long, with: Item): Boolean {
        val gi = grid.indexOfFirst { it.item.id == id }
        if (gi >= 0) { val p = grid[gi]; grid[gi] = Placed(with, p.page, p.x, p.y, 1, 1); return true }
        val di = dock.indexOfFirst { it?.id == id }
        if (di >= 0) { dock[di] = with; return true }
        return false
    }

    fun copy(): HomeLayout {
        val c = HomeLayout(cols, rows, dockSize)
        c.pages = pages
        c.nextId = nextId
        grid.mapTo(c.grid) { it.copy() }
        for (i in dock.indices) c.dock[i] = dock[i]?.copy()
        return c
    }

    private fun adopt(o: HomeLayout) {
        pages = o.pages
        nextId = o.nextId
        grid.clear(); grid.addAll(o.grid)
        for (i in dock.indices) dock[i] = o.dock[i]
    }

    /** Runs [f] on a copy and keeps the result only if it returned true. */
    private inline fun tx(f: HomeLayout.() -> Boolean): Boolean {
        val c = copy()
        if (!c.f()) return false
        adopt(c)
        return true
    }

    /** Used by the codec to restore saved counters. */
    internal fun restore(pages: Int, nextId: Long) {
        this.pages = pages.coerceAtLeast(1)
        this.nextId = nextId.coerceAtLeast(1)
    }
}
