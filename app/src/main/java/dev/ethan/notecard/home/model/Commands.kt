package dev.ethan.notecard.home.model

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.pow

/**
 * Commands you can type in search, like a little shell:
 *
 *   phone controls  wifi, bt, flashlight [on|off], dnd, brightness, nfc, airplane, location, volume…
 *   quick tools     calc 2+2 (or just 2+2), timer 10m, convert 2 cups to ml (or 2 cups to ml)
 *   NoteCard        theme worship, note "text", friends, pet the cat, notes
 *   launcher        reload, settings, export, import, widgets
 *
 * Pure Kotlin, unit tested: parse() only works out what was meant; the launcher does it.
 */
sealed class Command {
    abstract val title: String
    open val sub: String? get() = null

    data class Calc(val expr: String, val value: Double) : Command() {
        override val title get() = "= ${Commands.format(value)}"
        override val sub get() = expr
    }
    data class Convert(val amount: Double, val from: String, val to: String, val value: Double) : Command() {
        override val title get() = "${Commands.format(amount)} $from = ${Commands.format(value, 6)} $to"
    }
    data class Timer(val seconds: Int, val label: String?) : Command() {
        override val title get() = "Start a ${Commands.duration(seconds)} timer" + (label?.let { " for $it" } ?: "")
    }
    /** A phone setting: [what] is wifi, bluetooth, flashlight, dnd, brightness, nfc, airplane, location,
     *  volume, battery, internet or hotspot. [on] is set for "flashlight on/off". */
    data class Control(val what: String, val on: Boolean? = null) : Command() {
        override val title get() = when (what) {
            "flashlight" -> when (on) { true -> "Turn the flashlight on"; false -> "Turn the flashlight off"; null -> "Toggle the flashlight" }
            "wifi" -> "Wi-Fi"; "bluetooth" -> "Bluetooth"; "dnd" -> "Do not disturb"; "nfc" -> "NFC"
            "airplane" -> "Airplane mode"; "internet" -> "Internet"; else -> what.replaceFirstChar { it.uppercase() }
        }
    }
    data class Theme(val index: Int, val name: String) : Command() {
        override val title get() = "Switch to the $name theme"
    }
    data class NoteCard(val what: String, val text: String? = null) : Command() {
        override val title get() = when (what) {
            "note" -> "New note: ${text ?: ""}"
            "friends" -> "Open friends in NoteCard"
            "pet" -> "Pet the cat"
            else -> "Open your notes"
        }
    }
    data class Launcher(val what: String) : Command() {
        override val title get() = when (what) {
            "reload" -> "Reload the home screen"; "settings" -> "Home settings"; "export" -> "Export the layout"
            "import" -> "Import a layout"; "widgets" -> "Add a widget"; else -> what
        }
    }
}

object Commands {
    /** Works out what [query] asks for, or null if it isn't a command. [themes] are the theme names. */
    fun parse(query: String, themes: List<String> = emptyList()): Command? {
        val raw = query.trim()
        if (raw.isEmpty()) return null
        val q = raw.lowercase().replace(Regex("\\s+"), " ")
        val words = q.split(' ')
        val first = words[0]
        val rest = q.substringAfter(' ', "").trim()

        // Quick tools
        if (first == "calc" || first == "=") return calc(rest)
        if (first == "convert") return convert(rest)
        if (first == "timer") return timer(raw.substringAfter(' ', "").trim())
        looksLikeMath(q)?.let { return it }
        if (words.size >= 4 && (" to " in q || " in " in q)) convert(q)?.let { return it }

        // NoteCard
        if (first == "theme" && rest.isNotEmpty()) {
            val hit = SearchMatch.rank(rest, themes.indices.toList(), { themes[it] }).firstOrNull() ?: return null
            return Command.Theme(hit, themes[hit])
        }
        if (first == "note" && rest.isNotEmpty()) {
            val text = raw.substringAfter(' ').trim().removeSurrounding("\"").removeSurrounding("“", "”").trim()
            return if (text.isEmpty()) null else Command.NoteCard("note", text)
        }
        when (q) {
            "friends" -> return Command.NoteCard("friends")
            "pet", "pet the cat", "pet cat" -> return Command.NoteCard("pet")
            "notes", "notecard", "open notes" -> return Command.NoteCard("notes")
        }

        // Launcher
        when (q) {
            "reload", "restart" -> return Command.Launcher("reload")
            "settings", "home settings", "edit layout" -> return Command.Launcher("settings")
            "export" -> return Command.Launcher("export")
            "import" -> return Command.Launcher("import")
            "widgets", "widget" -> return Command.Launcher("widgets")
        }

        // Phone controls
        val on = when (words.lastOrNull()) { "on" -> true; "off" -> false; else -> null }
        val name = if (on != null) words.dropLast(1).joinToString(" ") else q
        CONTROLS[name]?.let { what -> return Command.Control(what, if (what == "flashlight") on else null) }
        return null
    }

    private val CONTROLS = mapOf(
        "wifi" to "wifi", "wi-fi" to "wifi", "wi fi" to "wifi",
        "bt" to "bluetooth", "bluetooth" to "bluetooth",
        "flashlight" to "flashlight", "torch" to "flashlight", "light" to "flashlight",
        "dnd" to "dnd", "do not disturb" to "dnd",
        "brightness" to "brightness", "nfc" to "nfc",
        "airplane" to "airplane", "airplane mode" to "airplane", "flight mode" to "airplane",
        "location" to "location", "gps" to "location",
        "volume" to "volume", "sound" to "volume",
        "battery" to "battery", "internet" to "internet", "data" to "internet", "hotspot" to "hotspot",
    )

    // ------------------------------------------------------------------ calculator

    private fun looksLikeMath(q: String): Command? {
        if (!q.any { it.isDigit() }) return null
        if (!q.any { it in "+-*/x×÷^%" }) return null
        if (!q.all { it.isDigit() || it in " .+-*/x×÷^%()," }) return null
        // a lone negative number isn't a sum
        if (Regex("^\\s*-?\\d+([.,]\\d+)?\\s*$").matches(q)) return null
        return calc(q)
    }

    fun calc(expr: String): Command.Calc? {
        if (expr.isBlank()) return null
        val v = try { Expr(expr).parse() } catch (e: Exception) { return null }
        if (v.isNaN() || v.isInfinite()) return null
        return Command.Calc(expr.trim(), v)
    }

    /** A small calculator: + - × ÷ ^ %, brackets, decimals. */
    private class Expr(s: String) {
        private val t = s.replace(" ", "").replace('×', '*').replace('÷', '/').replace(',', '.').replace('x', '*')
        private var i = 0
        fun parse(): Double { val v = sum(); if (i != t.length) throw IllegalArgumentException("junk"); return v }
        private fun sum(): Double {
            var v = product()
            while (i < t.length && (t[i] == '+' || t[i] == '-')) { val op = t[i++]; val r = product(); v = if (op == '+') v + r else v - r }
            return v
        }
        private fun product(): Double {
            var v = power()
            while (i < t.length && (t[i] == '*' || t[i] == '/' || t[i] == '%')) {
                val op = t[i++]; val r = power()
                v = when (op) { '*' -> v * r; '/' -> { if (r == 0.0) throw ArithmeticException(); v / r }; else -> v % r }
            }
            return v
        }
        private fun power(): Double {
            val b = unary()
            if (i < t.length && t[i] == '^') { i++; return b.pow(power()) }
            return b
        }
        private fun unary(): Double = if (i < t.length && t[i] == '-') { i++; -unary() } else if (i < t.length && t[i] == '+') { i++; unary() } else atom()
        private fun atom(): Double {
            if (i < t.length && t[i] == '(') { i++; val v = sum(); if (i >= t.length || t[i] != ')') throw IllegalArgumentException(); i++; return v }
            val start = i
            while (i < t.length && (t[i].isDigit() || t[i] == '.')) i++
            if (start == i) throw IllegalArgumentException("number expected")
            return t.substring(start, i).toDouble()
        }
    }

    // ------------------------------------------------------------------ conversions

    private class Unit(val kind: String, val toBase: Double, val name: String)
    private val UNITS: Map<String, Unit> = buildMap {
        fun add(kind: String, base: Double, name: String, vararg aliases: String) { for (a in aliases) put(a, Unit(kind, base, name)) }
        add("vol", 1.0, "ml", "ml", "milliliter", "milliliters", "millilitre", "millilitres")
        add("vol", 1000.0, "l", "l", "liter", "liters", "litre", "litres")
        // US measures, exact: 1 tsp = 4.92892159375 ml, and everything else is whole teaspoons.
        val tsp = 4.92892159375
        add("vol", tsp, "tsp", "tsp", "teaspoon", "teaspoons")
        add("vol", tsp * 3, "tbsp", "tbsp", "tablespoon", "tablespoons")
        add("vol", tsp * 6, "fl oz", "floz", "fl.oz")
        add("vol", tsp * 48, "cups", "cup", "cups")
        add("vol", tsp * 96, "pints", "pint", "pints", "pt")
        add("vol", tsp * 192, "quarts", "quart", "quarts", "qt")
        add("vol", tsp * 768, "gallons", "gallon", "gallons", "gal")
        add("mass", 1.0, "g", "g", "gram", "grams")
        add("mass", 1000.0, "kg", "kg", "kilo", "kilos", "kilogram", "kilograms")
        add("mass", 0.001, "mg", "mg", "milligram", "milligrams")
        add("mass", 28.3495, "oz", "oz", "ounce", "ounces")
        add("mass", 453.592, "lb", "lb", "lbs", "pound", "pounds")
        add("len", 0.001, "mm", "mm", "millimeter", "millimeters")
        add("len", 0.01, "cm", "cm", "centimeter", "centimeters")
        add("len", 1.0, "m", "m", "meter", "meters", "metre", "metres")
        add("len", 1000.0, "km", "km", "kilometer", "kilometers")
        add("len", 0.0254, "in", "in", "inch", "inches")
        add("len", 0.3048, "ft", "ft", "foot", "feet")
        add("len", 0.9144, "yd", "yd", "yard", "yards")
        add("len", 1609.344, "mi", "mi", "mile", "miles")
        add("temp", 0.0, "°C", "c", "°c", "celsius")
        add("temp", 0.0, "°F", "f", "°f", "fahrenheit")
        add("temp", 0.0, "K", "k", "kelvin")
    }

    fun convert(s: String): Command.Convert? {
        val t = s.lowercase().replace("fl oz", "floz").replace("fluid ounces", "floz").replace("fluid ounce", "floz").trim()
        val m = Regex("^(-?[\\d.,]+)\\s*([a-z°.]+)\\s+(?:to|in|into)\\s+([a-z°.]+)$").find(t) ?: return null
        val amount = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val from = UNITS[m.groupValues[2]] ?: return null
        val to = UNITS[m.groupValues[3]] ?: return null
        if (from.kind != to.kind) return null
        val value = if (from.kind == "temp") temp(amount, from.name, to.name) else amount * from.toBase / to.toBase
        return Command.Convert(amount, from.name, to.name, value)
    }

    private fun temp(v: Double, from: String, to: String): Double {
        val c = when (from) { "°F" -> (v - 32) * 5 / 9; "K" -> v - 273.15; else -> v }
        return when (to) { "°F" -> c * 9 / 5 + 32; "K" -> c + 273.15; else -> c }
    }

    // ------------------------------------------------------------------ timers

    /** "10m", "1h30m", "90s", "5 min", "2 minutes", "10" (minutes), optionally followed by a label. */
    fun timer(s: String): Command.Timer? {
        val t = s.trim()
        if (t.isEmpty()) return null
        val m = Regex("^((?:\\d+\\s*(?:hours|hour|hrs|hr|h|minutes|minute|mins|min|m|seconds|second|secs|sec|s)?(?![a-z])\\s*)+)(.*)$", RegexOption.IGNORE_CASE).find(t) ?: return null
        var secs = 0
        var parts = 0
        for (p in Regex("(\\d+)\\s*([a-z]*)", RegexOption.IGNORE_CASE).findAll(m.groupValues[1])) {
            val n = p.groupValues[1].toIntOrNull() ?: return null
            secs += n * when (p.groupValues[2].lowercase()) {
                "h", "hr", "hrs", "hour", "hours" -> 3600
                "s", "sec", "secs", "second", "seconds" -> 1
                else -> 60
            }
            parts++
        }
        if (parts == 0 || secs <= 0 || secs > 24 * 3600) return null
        return Command.Timer(secs, m.groupValues[2].trim().ifEmpty { null })
    }

    fun duration(secs: Int): String {
        val h = secs / 3600; val m = (secs % 3600) / 60; val s = secs % 60
        return listOfNotNull(if (h > 0) "${h}h" else null, if (m > 0) "${m}m" else null, if (s > 0) "${s}s" else null).joinToString(" ")
    }

    /** A number for people: no trailing zeros, at most [digits] significant digits. */
    fun format(v: Double, digits: Int = 10): String {
        val r = BigDecimal(v).round(MathContext(digits)).stripTrailingZeros()
        return if (r.scale() <= 0 && kotlin.math.abs(v) < 1e15) r.toBigInteger().toString() else r.toPlainString()
    }
}
