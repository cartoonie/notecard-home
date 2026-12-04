package dev.ethan.notecard.home.model

/**
 * Icon packs in the ADW / Nova format: an appfilter.xml that maps app components to drawables,
 *
 *   <item component="ComponentInfo{com.brave.browser/com.google.android.apps.chrome.Main}" drawable="brave" />
 *
 * This part is pure Kotlin (unit tested): reading component strings and building the map. The
 * Android side feeds it items from the pack's compiled res/xml/appfilter.xml or its
 * assets/appfilter.xml text.
 */
object IconPack {
    /** The intents icon packs answer to. */
    val PACK_ACTIONS = listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.teslacoilsw.launcher.THEME", "com.gau.go.launcherex.theme")

    /** "ComponentInfo{pkg/cls}" (or a bare "pkg/cls") to (pkg, full class name), or null. A class
     *  starting with "." is relative to the package. */
    fun component(s: String): Pair<String, String>? {
        val inner = s.trim().removePrefix("ComponentInfo{").removeSuffix("}").trim()
        val slash = inner.indexOf('/')
        if (slash <= 0 || slash == inner.lastIndex) return null
        val pkg = inner.substring(0, slash).trim()
        var cls = inner.substring(slash + 1).trim()
        if (pkg.isEmpty() || cls.isEmpty() || pkg.contains(' ') || cls.contains(' ')) return null
        if (cls.startsWith(".")) cls = pkg + cls
        return pkg to cls
    }

    /** Builds "pkg/cls" -> drawable name, plus "pkg" -> drawable name for the first icon of each
     *  package (used when an app's activity has been renamed since the pack was made). */
    fun map(items: Sequence<Pair<String, String>>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((comp, drawable) in items) {
            val c = component(comp) ?: continue
            val d = drawable.trim()
            if (d.isEmpty()) continue
            out.putIfAbsent("${c.first}/${c.second}", d)
            out.putIfAbsent(c.first, d)
        }
        return out
    }

    private val ITEM = Regex("""<item\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR = Regex("""(\w+)\s*=\s*"([^"]*)"""")

    /** Reads (component, drawable) pairs from appfilter.xml text (the assets/ copy). */
    fun parseText(xml: String): Sequence<Pair<String, String>> = ITEM.findAll(xml).mapNotNull { m ->
        val attrs = ATTR.findAll(m.value).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
        val c = attrs["component"] ?: return@mapNotNull null
        val d = attrs["drawable"] ?: return@mapNotNull null
        unescape(c) to unescape(d)
    }

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")

    /** The drawable for an app: its exact activity, else the package's first icon, else null. */
    fun lookup(map: Map<String, String>, pkg: String, cls: String): String? = map["$pkg/$cls"] ?: map[pkg]
}
