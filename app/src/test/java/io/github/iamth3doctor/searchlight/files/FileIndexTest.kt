package io.github.iamth3doctor.searchlight.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileIndexTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = System.currentTimeMillis()

    private fun touch(path: String, ageDays: Int = 100) {
        val f = File(tmp.root, path)
        f.parentFile!!.mkdirs()
        f.writeText("x")
        f.setLastModified(now - ageDays * 86_400_000L)
    }

    private fun build(): FileIndex {
        touch("Download/2024_Tax_Return.pdf")
        touch("Download/taxi receipt.jpg")
        touch("Download/syntax-notes.txt")
        touch("Documents/Résumé.docx")
        touch("Documents/Projects/searchlight.zip")
        touch("DCIM/Camera/IMG_0001.jpg", ageDays = 1)
        touch("Android/data/com.secret/cache.bin")
        touch("Android/media/com.whatsapp/WhatsApp/Media/Doc/menu.pdf")
        touch(".hidden/stuff.txt")
        touch("Music/.nomedia")
        return FileIndex.scan(tmp.root, now)!!
    }

    private fun names(index: FileIndex, q: String) = index.search(q, 10, now).map { it.name }

    @Test fun indexesEverythingButHiddenAndAppPrivate() {
        val all = build().entries.map { it.name }.toSet()
        assertTrue("2024_Tax_Return.pdf" in all)
        assertTrue("menu.pdf" in all)
        assertTrue("Projects" in all)
        assertTrue("cache.bin" !in all)
        assertTrue("stuff.txt" !in all)
        assertTrue(".nomedia" !in all)
    }

    @Test fun ranking() {
        val index = build()
        assertEquals("taxi receipt.jpg", names(index, "tax").first())
        assertEquals(listOf("taxi receipt.jpg", "2024_Tax_Return.pdf", "syntax-notes.txt"), names(index, "tax"))
        assertEquals("Résumé.docx", names(index, "resume").first())
        assertEquals("2024_Tax_Return.pdf", names(index, "taxreturn").first())
        assertEquals("2024_Tax_Return.pdf", names(index, "tax return").first())
        assertEquals("searchlight.zip", names(index, "searchlight").first())
        assertEquals("Projects", names(index, "projects").first())
        assertTrue(names(index, "q").isEmpty())
    }

    @Test fun typosAndWordOrder() {
        val index = build()
        // One typo, as app search forgives: a swap, a missing or extra letter.
        assertEquals("2024_Tax_Return.pdf", names(index, "retrun").first())
        assertEquals("searchlight.zip", names(index, "serachlight").first())
        assertEquals("Projects", names(index, "projcts").first())
        // Every word, any order.
        assertEquals("2024_Tax_Return.pdf", names(index, "return tax").first())
        // A real match always comes before a typo guess, and short queries don't guess.
        assertTrue(names(index, "zzzz").isEmpty())
        assertTrue(names(index, "txa").isEmpty())
    }

    @Test fun oneTypo() {
        assertTrue(FileMatcher.oneTypo("reciept", "receipt.pdf"))
        assertTrue(FileMatcher.oneTypo("reciept", "receipts_2024.pdf"))
        assertTrue(FileMatcher.oneTypo("invioce", "invoice_march.pdf"))
        assertTrue(FileMatcher.oneTypo("manual", "manuel_v2.pdf"))
        assertTrue(!FileMatcher.oneTypo("budget", "widget.txt"))
        assertTrue(!FileMatcher.oneTypo("abcd", "xyz.pdf"))
    }

    @Test fun mediaStoreEntriesSearchLikeWalkedOnes() {
        val index = FileIndex("/s", listOf("/s/Download", "/s/Documents"), listOf(
            FileEntry(0, "Lease Agreement.pdf", 10, now, false, storeId = 7, mime = "application/pdf"),
            FileEntry(1, "notes.txt", 10, now, false, storeId = 8, mime = "text/plain"),
        ), now)
        val hit = index.searchScored("lease", 10, now).single().first
        assertEquals(7L, hit.storeId)
        assertEquals("Download", index.relativeDirOf(hit))
        assertEquals("notes.txt", names(index, "notse").single())
    }

    @Test fun pathsAndRoundTrip() {
        val index = build()
        val menu = index.entries.first { it.name == "menu.pdf" }
        assertEquals("Android/media/com.whatsapp/WhatsApp/Media/Doc", index.relativeDirOf(menu))
        assertTrue(index.pathOf(menu).endsWith("/Android/media/com.whatsapp/WhatsApp/Media/Doc/menu.pdf"))

        val file = File(tmp.root, "index.bin")
        index.write(file)
        val back = FileIndex.read(file)!!
        assertEquals(index.entries.size, back.entries.size)
        assertEquals(index.dirs, back.dirs)
        assertEquals(names(index, "tax"), names(back, "tax"))
    }
}
