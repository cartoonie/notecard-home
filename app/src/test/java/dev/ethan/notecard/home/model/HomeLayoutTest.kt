package dev.ethan.notecard.home.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    private fun app(n: String) = AppRef("pkg.$n", "pkg.$n.Main")

    /** Every rule the layout promises (see Layout.kt). */
    private fun assertValid(l: HomeLayout) {
        val ids = l.everything().map { it.id }
        assertEquals("ids are unique", ids.size, ids.toSet().size)
        for (p in l.grid) {
            assertTrue("inside the grid", p.x >= 0 && p.y >= 0 && p.x + p.w <= l.cols && p.y + p.h <= l.rows && p.page in 0 until l.pages)
            for (q in l.grid) if (p !== q) {
                assertFalse("no overlaps", p.page == q.page && p.x < q.x + q.w && q.x < p.x + p.w && p.y < q.y + q.h && q.y < p.y + p.h)
            }
        }
        for (f in l.folders()) {
            assertTrue("folders hold two or more", f.items.size >= 2)
            assertTrue("no folders in folders", f.items.none { it is FolderItem })
        }
        assertTrue("next id is free", ids.all { it < l.nextId })
    }

    @Test fun addsAppsLeftToRightTopToBottomThenNewPage() {
        val l = HomeLayout(4, 5)
        val placed = (0 until 21).map { l.addApp(app("a$it")) }
        assertEquals(Where.Grid(0, 0, 0), l.where(placed[0].id))
        assertEquals(Where.Grid(0, 3, 0), l.where(placed[3].id))
        assertEquals(Where.Grid(0, 0, 1), l.where(placed[4].id))
        assertEquals(Where.Grid(1, 0, 0), l.where(placed[20].id))
        assertEquals(2, l.pages)
        assertValid(l)
    }

    @Test fun addFillsGapsFirst() {
        val l = HomeLayout(4, 5)
        val a = l.addApp(app("a"))
        l.addApp(app("b"))
        assertTrue(l.remove(a.id))
        val c = l.addApp(app("c"))
        assertEquals(Where.Grid(0, 0, 0), l.where(c.id))
    }

    @Test fun moveToFreeCell() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        assertTrue(l.moveToGrid(a.id, 0, 2, 3))
        assertEquals(Where.Grid(0, 2, 3), l.where(a.id))
        assertValid(l)
    }

    @Test fun moveToTakenCellFailsAndChangesNothing() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        val b = l.addApp(app("b"))
        assertFalse(l.moveToGrid(a.id, 0, 1, 0))
        assertEquals(Where.Grid(0, 0, 0), l.where(a.id))
        assertEquals(Where.Grid(0, 1, 0), l.where(b.id))
    }

    @Test fun moveOutsideGridFails() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        assertFalse(l.moveToGrid(a.id, 0, 4, 0))
        assertFalse(l.moveToGrid(a.id, 0, 0, 5))
        assertFalse(l.moveToGrid(a.id, -1, 0, 0))
        assertFalse(l.moveToGrid(a.id, 2, 0, 0)) // page 2 when there's only page 0 (page 1 would be new)
        assertEquals(Where.Grid(0, 0, 0), l.where(a.id))
    }

    @Test fun moveToNewPageThenCompactRemovesEmptyPage() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        assertTrue(l.moveToGrid(a.id, 1, 0, 0))
        assertEquals(2, l.pages)
        l.compact()
        assertEquals(1, l.pages)
        assertEquals(Where.Grid(0, 0, 0), l.where(a.id))
    }

    @Test fun dockMovesAndRefusesTakenSlot() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        val b = l.addApp(app("b"))
        assertTrue(l.moveToDock(a.id, 2))
        assertEquals(Where.Dock(2), l.where(a.id))
        assertFalse(l.moveToDock(b.id, 2))
        assertEquals(Where.Grid(0, 1, 0), l.where(b.id))
        assertFalse(l.moveToDock(b.id, 4))
        assertTrue(l.moveToGrid(a.id, 0, 3, 4))
        assertNull(l.dock[2])
        assertValid(l)
    }

    @Test fun dropAppOnAppMakesFolderInTargetsPlace() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        val b = l.addApp(app("b"))
        assertTrue(l.dropOnto(b.id, a.id, "Games"))
        val w = l.where(a.id) as Where.InFolder
        val f = l.item(w.folderId) as FolderItem
        assertEquals("Games", f.name)
        assertEquals(listOf(a.id, b.id), f.items.map { it.id })
        assertEquals(Where.Grid(0, 0, 0), l.where(f.id))
        assertEquals(1, l.grid.size)
        assertValid(l)
    }

    @Test fun dropOnFolderAddsAndOntoItselfFails() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        val b = l.addApp(app("b"))
        val c = l.addApp(app("c"))
        l.dropOnto(b.id, a.id)
        val f = l.folders().single()
        assertTrue(l.dropOnto(c.id, f.id))
        assertEquals(3, (l.item(f.id) as FolderItem).items.size) // items are replaced on every change: look them up by id
        assertFalse(l.dropOnto(c.id, f.id)) // already in it
        assertFalse(l.dropOnto(a.id, a.id))
        assertValid(l)
    }

    @Test fun newAppDroppedOntoAppOrFolder() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        val n1 = AppItem(l.newId(), app("new1"))
        assertTrue(l.addOnto(n1, a.id))
        val f = l.folders().single()
        assertEquals(listOf(a.id, n1.id), f.items.map { it.id })
        val n2 = AppItem(l.newId(), app("new2"))
        assertTrue(l.addOnto(n2, f.id))
        assertFalse(l.addOnto(n2, f.id)) // already there
        assertFalse(l.addOnto(AppItem(l.newId(), app("x")), 999))
        assertFalse(l.addOnto(AppItem(l.newId(), app("y")), n1.id)) // n1 is inside a folder
        assertValid(l)
    }

    @Test fun foldersDontNest() {
        val l = HomeLayout()
        val a = l.addApp(app("a")); val b = l.addApp(app("b"))
        val c = l.addApp(app("c")); val d = l.addApp(app("d"))
        l.dropOnto(b.id, a.id); l.dropOnto(d.id, c.id)
        val (f1, f2) = l.folders()
        assertFalse(l.dropOnto(f1.id, f2.id))
        assertFalse(l.dropOnto(f1.id, c.id))
        assertValid(l)
    }

    @Test fun takingSecondToLastOutUnwrapsFolder() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        val b = l.addApp(app("b"))
        l.dropOnto(b.id, a.id)
        val f = l.folders().single()
        assertTrue(l.moveToGrid(b.id, 0, 3, 3))
        assertNull(l.item(f.id))
        assertEquals(Where.Grid(0, 0, 0), l.where(a.id))
        assertEquals(Where.Grid(0, 3, 3), l.where(b.id))
        assertValid(l)
    }

    @Test fun movingOutOfFolderToFoldersOwnCellWorksAfterUnwrapOnlyIfFree() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        val b = l.addApp(app("b"))
        l.dropOnto(b.id, a.id)
        // The folder's cell becomes a's after unwrapping, so it isn't free: nothing changes.
        assertFalse(l.moveToGrid(b.id, 0, 0, 0))
        assertEquals(1, l.folders().size)
        assertValid(l)
    }

    @Test fun folderInDockWorks() {
        val l = HomeLayout()
        val a = l.addApp(app("a")); val b = l.addApp(app("b"))
        assertTrue(l.moveToDock(a.id, 0))
        assertTrue(l.dropOnto(b.id, a.id))
        val f = l.dock[0] as FolderItem
        assertEquals(2, f.items.size)
        assertTrue(l.remove(a.id))
        assertEquals(b.id, l.dock[0]?.id)
        assertValid(l)
    }

    @Test fun removePackageClearsEverywhere() {
        val l = HomeLayout()
        val a = l.addApp(AppRef("gone", "gone.Main"))
        val a2 = l.addApp(AppRef("gone", "gone.Second"))
        val b = l.addApp(app("b"))
        val c = l.addApp(app("c"))
        l.addShortcut("gone", "s1", 0, "Thing")
        l.dropOnto(a2.id, b.id)
        l.moveToDock(c.id, 1)
        assertEquals(3, l.removePackage("gone", 0))
        assertNull(l.item(a.id))
        assertEquals(Where.Grid(0, 2, 0), l.where(b.id)) // the folder became b again, in its spot
        assertEquals(Where.Dock(1), l.where(c.id))
        assertValid(l)
    }

    @Test fun removePackageOnlyForThatProfile() {
        val l = HomeLayout()
        l.addApp(AppRef("x", "x.Main", 0))
        val work = l.addApp(AppRef("x", "x.Main", 10))
        assertEquals(1, l.removePackage("x", 0))
        assertNotNull(l.item(work.id))
    }

    @Test fun renameAppAndReset() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        assertTrue(l.rename(a.id, "  Mail  "))
        assertEquals("Mail", (l.item(a.id) as AppItem).label)
        assertTrue(l.rename(a.id, " "))
        assertNull((l.item(a.id) as AppItem).label)
        assertFalse(l.rename(999, "x"))
    }

    @Test fun containsSeesFoldersAndDock() {
        val l = HomeLayout()
        val a = l.addApp(app("a")); val b = l.addApp(app("b")); val c = l.addApp(app("c"))
        l.dropOnto(b.id, a.id); l.moveToDock(c.id, 3)
        assertTrue(l.contains(app("a")))
        assertTrue(l.contains(app("b")))
        assertTrue(l.contains(app("c")))
        assertFalse(l.contains(app("z")))
    }

    @Test fun reorderInFolder() {
        val l = HomeLayout()
        val a = l.addApp(app("a")); val b = l.addApp(app("b")); val c = l.addApp(app("c"))
        l.dropOnto(b.id, a.id); val f = l.folders().single(); l.dropOnto(c.id, f.id)
        assertTrue(l.reorderInFolder(c.id, 0))
        assertEquals(listOf(c.id, a.id, b.id), (l.item(f.id) as FolderItem).items.map { it.id })
        assertFalse(l.reorderInFolder(f.id, 0))
    }

    @Test fun bigItemsFitCheckAndStayOutOfDock() {
        val l = HomeLayout()
        val w = AppItem(l.newId(), app("widget"))
        assertTrue(l.place(w, 0, 0, 0, 2, 2))
        assertFalse(l.fits(0, 1, 1))
        assertTrue(l.fits(0, 2, 0))
        assertEquals(Where.Grid(0, 2, 0), l.firstFree())
        assertFalse(l.moveToDock(w.id, 0))
        assertFalse(l.place(AppItem(l.newId(), app("x")), 0, 3, 0, 2, 1))
        assertValid(l)
    }

    @Test fun widgetsTakeTheirSpaceAndStayOnTheGrid() {
        val l = HomeLayout()
        val a = l.addApp(app("a"))
        val w = l.addWidget(7, "p/q", 4, 2)
        assertEquals(Where.Grid(0, 0, 1), l.where(w.id)) // the first 4x2 gap is under a's row
        val b = l.addApp(app("b"))
        assertEquals(Where.Grid(0, 1, 0), l.where(b.id))
        val c = l.addApp(app("c"))
        assertEquals(Where.Grid(0, 2, 0), l.where(c.id))
        assertFalse(l.moveToDock(w.id, 0))
        assertFalse(l.dropOnto(a.id, w.id))
        assertFalse(l.dropOnto(w.id, a.id))
        assertFalse(l.addOnto(AppItem(l.newId(), app("n")), w.id))
        assertFalse(l.rename(w.id, "x"))
        assertTrue(l.moveToGrid(w.id, 0, 0, 3))
        assertFalse(l.moveToGrid(w.id, 0, 1, 4)) // would hang off the bottom
        assertValid(l)
    }

    @Test fun resizeOnlyIntoFreeSpace() {
        val l = HomeLayout()
        val w = l.addWidget(7, "p/q", 2, 1)
        val a = l.addApp(app("a"))   // lands at (2,0)
        assertEquals(Where.Grid(0, 2, 0), l.where(a.id))
        assertFalse(l.resize(w.id, 3, 1))
        assertTrue(l.resize(w.id, 2, 3))
        assertEquals(3, l.placed(w.id)!!.h)
        assertFalse(l.resize(w.id, 2, 6))
        assertFalse(l.resize(999, 1, 1))
        assertValid(l)
    }

    @Test fun uninstallingAWidgetsAppRemovesIt() {
        val l = HomeLayout()
        l.addWidget(7, "gone/gone.W", 2, 2)
        l.addApp(app("a"))
        assertEquals(1, l.removePackage("gone", 0))
        assertTrue(l.widgets().isEmpty())
        assertValid(l)
    }

    @Test fun repairFixesOverlapsDuplicatesAndLoneFolders() {
        val l = HomeLayout()
        l.grid.add(Placed(AppItem(1, app("a")), 0, 0, 0))
        l.grid.add(Placed(AppItem(2, app("b")), 0, 0, 0))           // overlaps a
        l.grid.add(Placed(AppItem(1, app("dup")), 0, 1, 0))         // duplicate id
        l.grid.add(Placed(AppItem(3, app("c")), 0, 9, 9))           // outside
        l.grid.add(Placed(FolderItem(4, "x", mutableListOf(AppItem(5, app("d")))), 0, 2, 0)) // lone
        l.dock[0] = AppItem(6, app("e"))
        assertTrue(l.repair() > 0)
        assertValid(l)
        assertEquals(setOf(1L, 2L, 3L, 5L, 6L), l.everything().map { it.id }.toSet())
        assertEquals(Where.Grid(0, 2, 0), l.where(5))
    }

    @Test fun failedMovesNeverLoseIcons() {
        // A fuzz test: random moves, drops and removes; the layout stays valid and nothing that
        // wasn't removed on purpose disappears.
        val r = java.util.Random(42)
        val l = HomeLayout()
        val alive = HashSet<Long>()
        repeat(30) { alive.add(l.addApp(app("a$it")).id) }
        repeat(2000) {
            val ids = l.everything().filter { it !is FolderItem }.map { it.id }
            val id = ids[r.nextInt(ids.size)]
            when (r.nextInt(5)) {
                0 -> l.moveToGrid(id, r.nextInt(l.pages + 1), r.nextInt(5) - 1, r.nextInt(6) - 1)
                1 -> l.moveToDock(id, r.nextInt(5))
                2 -> l.everything().let { all -> l.dropOnto(id, all[r.nextInt(all.size)].id) }
                3 -> if (r.nextInt(10) == 0 && alive.size > 5) { if (l.remove(id)) alive.remove(id) }
                else -> l.compact()
            }
            assertValid(l)
            assertEquals(alive, l.everything().filter { it !is FolderItem }.map { it.id }.toSet())
        }
    }
}
