package dev.ethan.notecard.home.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LayoutCodecTest {
    private fun sample(): HomeLayout {
        val l = HomeLayout()
        val a = l.addApp(AppRef("com.a", "com.a.Main"))
        val b = l.addApp(AppRef("com.b", "com.b.Main", 10), label = "Work \"B\"")
        l.addApp(AppRef("com.c", "com.c.Main"))
        val d = l.addApp(AppRef("com.d", "com.d.Main"))
        l.dropOnto(b.id, a.id, "Stuff ✨")
        l.moveToDock(d.id, 3)
        l.addShortcut("com.brave.browser", "bookmark-1", 0, "Recipes")
        val e = l.addApp(AppRef("com.e", "com.e.Main"))
        l.moveToGrid(e.id, 1, 2, 4)
        return l
    }

    @Test fun roundTripKeepsEverything() {
        val l = sample()
        val text = LayoutCodec.encode(l)
        val back = LayoutCodec.decode(text)
        assertEquals(text, LayoutCodec.encode(back))
        assertEquals(2, back.pages)
        assertEquals(l.nextId, back.nextId)
        val f = back.folders().single()
        assertEquals("Stuff ✨", f.name)
        assertEquals("Work \"B\"", (f.items[1] as AppItem).label)
        assertEquals(10L, (f.items[1] as AppItem).app.user)
        assertEquals("com.d", (back.dock[3] as AppItem).app.pkg)
        assertEquals("Recipes", back.everything().filterIsInstance<ShortcutItem>().single().label)
    }

    @Test fun rejectsThingsThatArentLayouts() {
        for (t in listOf("", "nope", "{}", "[]", "{\"format\":\"something-else\",\"v\":1}", "{\"format\":\"notecard-home-layout\"}")) {
            try { LayoutCodec.decode(t); fail("accepted: $t") } catch (e: LayoutCodec.BadLayout) { }
        }
    }

    @Test fun skipsUnknownItemTypesFromNewerVersions() {
        val t = """{"format":"notecard-home-layout","v":2,"cols":4,"rows":5,"pages":1,"next":5,
            "grid":[{"p":0,"x":0,"y":0,"w":2,"h":2,"item":{"t":"sticker","id":1,"art":"x"}},
                    {"p":0,"x":2,"y":0,"item":{"t":"app","id":2,"pkg":"p","cls":"p.M","user":0}}],
            "dock":[null,null,null,null],"future":{"anything":true}}"""
        val l = LayoutCodec.decode(t)
        assertEquals(1, l.grid.size)
        assertEquals(Where.Grid(0, 2, 0), l.where(2))
    }

    @Test fun repairsWhatItReads() {
        val t = """{"format":"notecard-home-layout","v":1,"pages":3,"next":1,
            "grid":[{"p":0,"x":0,"y":0,"item":{"t":"app","id":7,"pkg":"p","cls":"p.M"}},
                    {"p":0,"x":0,"y":0,"item":{"t":"app","id":8,"pkg":"q","cls":"q.M"}},
                    {"p":2,"x":1,"y":1,"item":{"t":"folder","id":9,"name":"","items":[{"t":"app","id":10,"pkg":"r","cls":"r.M"}]}},
                    {"p":0,"x":1,"y":0,"item":{"t":"app","id":11,"pkg":"","cls":"x"}}],
            "dock":[{"t":"app","id":7,"pkg":"dup","cls":"dup.M"}]}"""
        val l = LayoutCodec.decode(t)
        // dock wins the duplicate id; the overlapping app moves; the lone folder unwraps; the blank one is dropped;
        // the empty page 1 goes away.
        assertEquals("dup", (l.dock[0] as AppItem).app.pkg)
        assertEquals(2, l.pages)
        assertEquals(setOf(7L, 8L, 10L), l.everything().map { it.id }.toSet())
        assertEquals(Where.Grid(1, 1, 1), l.where(10))
        assertTrue(l.nextId > 10)
        assertNull(l.item(9))
    }

    @Test fun widgetsRoundTrip() {
        val l = HomeLayout()
        val w = l.addWidget(42, "dev.ethan.notecard/dev.ethan.notecard.CatWidget", 4, 2)
        val back = LayoutCodec.decode(LayoutCodec.encode(l))
        val bw = back.widgets().single()
        assertEquals(42, bw.widgetId)
        assertEquals("dev.ethan.notecard", bw.pkg)
        val p = back.placed(w.id)!!
        assertEquals(4, p.w); assertEquals(2, p.h)
    }

    @Test fun widgetsInTheDockOrAFolderAreDropped() {
        val t = """{"format":"notecard-home-layout","v":1,
            "grid":[{"p":0,"x":0,"y":0,"item":{"t":"folder","id":1,"name":"f","items":[
                {"t":"app","id":2,"pkg":"a","cls":"a.M"},{"t":"app","id":3,"pkg":"b","cls":"b.M"},
                {"t":"widget","id":4,"wid":9,"provider":"p/q"}]}}],
            "dock":[{"t":"widget","id":5,"wid":10,"provider":"p/q"}]}"""
        val l = LayoutCodec.decode(t)
        assertTrue(l.widgets().isEmpty())
        assertNull(l.dock[0])
        assertEquals(listOf(2L, 3L), l.folders().single().items.map { it.id })
    }

    @Test fun nestedFoldersInAFileAreDropped() {
        val t = """{"format":"notecard-home-layout","v":1,
            "grid":[{"p":0,"x":0,"y":0,"item":{"t":"folder","id":1,"name":"f","items":[
                {"t":"app","id":2,"pkg":"a","cls":"a.M"},{"t":"app","id":3,"pkg":"b","cls":"b.M"},
                {"t":"folder","id":4,"name":"inner","items":[{"t":"app","id":5,"pkg":"c","cls":"c.M"},{"t":"app","id":6,"pkg":"d","cls":"d.M"}]}]}}],
            "dock":[]}"""
        val l = LayoutCodec.decode(t)
        assertEquals(listOf(2L, 3L), l.folders().single().items.map { it.id })
    }
}
