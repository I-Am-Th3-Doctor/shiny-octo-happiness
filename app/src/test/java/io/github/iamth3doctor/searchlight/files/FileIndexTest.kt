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
        touch("Documents/.env")
        touch("Documents/README")
        touch("DCIM/.thumbnails/123.jpg")
        touch("Download/app/cache/blob.tmp")
        touch("Download/Work/Report Q3.docx")
        return FileIndex.scan(tmp.root, now)!!
    }

    private fun names(index: FileIndex, q: String) = index.search(q, 10, now).map { it.name }

    @Test fun indexesEverythingButJunk() {
        val index = build()
        val all = index.entries.map { it.name }.toSet()
        assertTrue("2024_Tax_Return.pdf" in all)
        assertTrue("menu.pdf" in all)
        assertTrue("Projects" in all)
        assertTrue("README" in all) // no extension
        // Hidden files stay, marked hidden.
        assertTrue("stuff.txt" in all)
        assertTrue(".env" in all)
        assertTrue(index.isHidden(index.entries.first { it.name == ".env" }))
        assertTrue(index.isHidden(index.entries.first { it.name == "stuff.txt" }))
        assertTrue(!index.isHidden(index.entries.first { it.name == "README" }))
        // Junk goes, counted.
        assertTrue("cache.bin" !in all)
        assertTrue(".nomedia" !in all)
        assertTrue("123.jpg" !in all)
        assertTrue("blob.tmp" !in all)
        assertEquals(1, index.excluded[FileJunk.Rule.MARKERS.ordinal])
        assertEquals(1, index.excluded[FileJunk.Rule.THUMBNAILS.ordinal])
        assertEquals(1, index.excluded[FileJunk.Rule.CACHE.ordinal])
        assertEquals(1, index.excluded[FileJunk.Rule.APP_PRIVATE.ordinal])
    }

    @Test fun extensionAndPath() {
        val index = build()
        // "pdf": every PDF, as a type match (names with "pdf" in them would come first).
        assertEquals(setOf("2024_Tax_Return.pdf", "menu.pdf"), names(index, "pdf").toSet())
        assertEquals(listOf("Report Q3.docx"), names(index, "download/report"))
        assertEquals("Report Q3.docx", names(index, "work/rep").first())
        // A folder's name finds what's in it, after anything named that.
        assertTrue("Report Q3.docx" in names(index, "work"))
        assertEquals("Work", names(index, "work").first())
        assertEquals("README", names(index, "readme").single())
        assertEquals(".env", names(index, "env").first())
    }

    @Test fun junkRules() {
        assertEquals(FileJunk.Rule.APP_PRIVATE, FileJunk.ofDir("Android/data/com.x"))
        assertEquals(null, FileJunk.ofDir("Android/media/com.whatsapp"))
        assertEquals(FileJunk.Rule.THUMBNAILS, FileJunk.ofDir("DCIM/.thumbnails"))
        assertEquals(FileJunk.Rule.CACHE, FileJunk.ofDir("Download/.cache/x"))
        assertEquals(FileJunk.Rule.TRASH, FileJunk.ofName(".trashed-1700000000-photo.jpg"))
        assertEquals(null, FileJunk.ofName(".bashrc"))
        assertEquals(null, FileJunk.ofDir("Documents/cached-recipes"))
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
