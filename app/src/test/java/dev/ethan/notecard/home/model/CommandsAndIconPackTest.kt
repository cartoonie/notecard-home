package dev.ethan.notecard.home.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandsTest {
    private val themes = listOf("Amber", "Green", "Worship", "Merseybeat", "Riced", "Old School", "Furtiger Aero")

    @Test fun calculator() {
        assertEquals("= 4", Commands.parse("calc 2+2")!!.title)
        assertEquals("= 14", Commands.parse("2 + 3 * 4")!!.title)
        assertEquals("= 20", Commands.parse("(2+3)*4")!!.title)
        assertEquals("= 0.5", Commands.parse("1/2")!!.title)
        assertEquals("= 1024", Commands.parse("2^10")!!.title)
        assertEquals("= 2.5", Commands.parse("5 ÷ 2")!!.title)
        assertEquals("= 12", Commands.parse("3x4")!!.title)
        assertEquals("= -6", Commands.parse("= -2*3")!!.title)
        assertEquals("= 0.3333333333", Commands.parse("1/3")!!.title)
        assertNull(Commands.parse("1/0"))
        assertNull(Commands.parse("2+"))
        assertNull(Commands.parse("-5"))
        assertNull(Commands.parse("brave"))
    }

    @Test fun conversions() {
        assertEquals("2 cups = 473.176 ml", Commands.parse("convert 2 cups to ml")!!.title)
        assertEquals("1 lb = 453.592 g", Commands.parse("1 pound in grams")!!.title)
        assertEquals("100 °C = 212 °F", Commands.parse("convert 100 c to f")!!.title)
        assertEquals("3 tbsp = 9 tsp", Commands.parse("3 tbsp to tsp")!!.title)
        assertEquals("8 fl oz = 1 cups", Commands.parse("8 fl oz to cups")!!.title)
        assertEquals("1 gallon = 3.78541 l".replace("gallon", "gallons"), Commands.parse("1 gallon to liters")!!.title)
        assertNull(Commands.parse("convert 2 cups to kg")) // volume to mass doesn't work
        assertNull(Commands.parse("convert 2 bananas to ml"))
    }

    @Test fun timers() {
        assertEquals(600, (Commands.parse("timer 10m") as Command.Timer).seconds)
        assertEquals(5400, (Commands.parse("timer 1h30m") as Command.Timer).seconds)
        assertEquals(90, (Commands.parse("timer 90s") as Command.Timer).seconds)
        assertEquals(300, (Commands.parse("timer 5 min") as Command.Timer).seconds)
        assertEquals(600, (Commands.parse("timer 10") as Command.Timer).seconds)
        val pasta = Commands.parse("timer 12m Pasta") as Command.Timer
        assertEquals(720, pasta.seconds); assertEquals("Pasta", pasta.label)
        assertEquals("Start a 1h 30m timer", Commands.parse("timer 90 minutes")!!.title)
        assertNull(Commands.parse("timer"))
        assertNull(Commands.parse("timer soon"))
    }

    @Test fun phoneControls() {
        assertEquals(Command.Control("wifi"), Commands.parse("WiFi"))
        assertEquals(Command.Control("bluetooth"), Commands.parse("bt"))
        assertEquals(Command.Control("flashlight", true), Commands.parse("flashlight on"))
        assertEquals(Command.Control("flashlight", false), Commands.parse("torch off"))
        assertEquals(Command.Control("dnd"), Commands.parse("do not disturb"))
        assertEquals(Command.Control("airplane"), Commands.parse("airplane mode"))
        assertNull(Commands.parse("wifi password"))
    }

    @Test fun noteCardAndLauncher() {
        assertEquals(Command.Theme(2, "Worship"), Commands.parse("theme worship", themes))
        assertEquals(Command.Theme(5, "Old School"), Commands.parse("theme old", themes))
        assertNull(Commands.parse("theme zzz", themes))
        assertEquals(Command.NoteCard("note", "buy milk"), Commands.parse("note \"buy milk\""))
        assertEquals(Command.NoteCard("note", "Call Mom"), Commands.parse("note Call Mom"))
        assertEquals(Command.NoteCard("pet"), Commands.parse("pet the cat"))
        assertEquals(Command.NoteCard("friends"), Commands.parse("friends"))
        assertEquals(Command.Launcher("reload"), Commands.parse("reload"))
        assertEquals(Command.Launcher("settings"), Commands.parse("edit layout"))
        assertNull(Commands.parse("spotify"))
        assertNull(Commands.parse(""))
    }

    @Test fun numbersForPeople() {
        assertEquals("4", Commands.format(4.0))
        assertEquals("0.1", Commands.format(0.1))
        assertEquals("473.176", Commands.format(473.176))
        assertEquals("1h 5s", Commands.duration(3605))
    }
}

class IconPackTest {
    @Test fun readsComponents() {
        assertEquals("com.brave.browser" to "com.google.android.apps.chrome.Main", IconPack.component("ComponentInfo{com.brave.browser/com.google.android.apps.chrome.Main}"))
        assertEquals("a.b" to "a.b.Main", IconPack.component("ComponentInfo{a.b/.Main}"))
        assertEquals("a.b" to "a.b.Main", IconPack.component(" a.b/a.b.Main "))
        assertNull(IconPack.component("ComponentInfo{}"))
        assertNull(IconPack.component("ComponentInfo{nopackage}"))
        assertNull(IconPack.component("ComponentInfo{/x}"))
        assertNull(IconPack.component("ComponentInfo{a.b/}"))
        assertNull(IconPack.component(":LAUNCHER_ACTION_APP_DRAWER"))
    }

    @Test fun parsesAppfilterTextAndBuildsTheMap() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <resources>
              <iconback img1="iconback" />
              <item component="ComponentInfo{com.brave.browser/com.google.android.apps.chrome.Main}" drawable="brave" />
              <item drawable="brave_alt" component="ComponentInfo{com.brave.browser/com.brave.Other}"/>
              <item component="ComponentInfo{com.android.chrome/.Main}" drawable="chrome" />
              <item component="ComponentInfo{com.android.chrome/.Main}" drawable="chrome_dupe" />
              <item component=":BROKEN" drawable="x" />
              <item component="ComponentInfo{a.b/a.b.M}" drawable="" />
              <item component="ComponentInfo{q.r/q.r.Main}" drawable="tom &amp; jerry" />
            </resources>"""
        val m = IconPack.map(IconPack.parseText(xml))
        assertEquals("brave", IconPack.lookup(m, "com.brave.browser", "com.google.android.apps.chrome.Main"))
        assertEquals("brave_alt", IconPack.lookup(m, "com.brave.browser", "com.brave.Other"))
        assertEquals("brave", IconPack.lookup(m, "com.brave.browser", "com.brave.Renamed")) // falls back to the package
        assertEquals("chrome", IconPack.lookup(m, "com.android.chrome", "com.android.chrome.Main"))
        assertEquals("tom & jerry", IconPack.lookup(m, "q.r", "q.r.Main"))
        assertNull(IconPack.lookup(m, "a.b", "a.b.M"))
        assertNull(IconPack.lookup(m, "not.there", "x"))
        assertTrue(IconPack.PACK_ACTIONS.contains("org.adw.launcher.THEMES"))
    }
}
