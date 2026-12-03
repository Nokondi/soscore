package org.soscore.app.files

import java.io.File
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** Drafts and the last file open are kept between runs, and a draft that's been dealt with goes. */
class DocumentStoreTest {
    private val dir: File = Files.createTempDirectory("store").toFile()
    private val store = DocumentStore(File(dir, "documents"))
    private val sonata = DocumentStore.Document(
        "content://files/1",
        "Sonata.mxl",
        compressed = true,
        dropsContent = true,
    )

    @Test
    fun `a draft is kept with its file, and forgotten`() {
        assertNull(store.draft())
        store.saveDraft("<score/>".toByteArray(), sonata)
        val draft = assertNotNull(store.draft())
        assertContentEquals("<score/>".toByteArray(), draft.bytes)
        assertEquals(sonata, draft.document)
        // A later draft replaces it.
        store.saveDraft("<later/>".toByteArray(), sonata.copy(uri = null, name = "Untitled score"))
        assertEquals(
            DocumentStore.Document(null, "Untitled score", compressed = true, dropsContent = true),
            store.draft()?.document,
        )
        store.clearDraft()
        assertNull(store.draft())
    }

    @Test
    fun `the last file open is remembered, and a new score, never saved, isn't`() {
        store.rememberDocument(sonata)
        assertEquals(sonata, store.lastDocument())
        store.rememberDocument(DocumentStore.Document(null, "Untitled score"))
        assertNull(store.lastDocument())
    }

    @Test
    fun `nothing kept reads as nothing, even half written`() {
        File(dir, "documents").mkdirs()
        File(dir, "documents/draft.properties").writeText("not=a draft")
        assertNull(store.draft())
        File(dir, "documents/draft.bin").writeBytes(byteArrayOf(0, 0, 0, 1, 0, 0, 1, 0, 1, 2))
        assertNull(store.draft())
    }

    @Test
    fun `drafts written at once land whole or not at all, and none takes the draft away`() {
        val pieces = (0 until WRITERS).map { "<piece$it/>".toByteArray() to sonata.copy(name = "Piece$it.musicxml") }
        val failures = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
        val threads = pieces.map { (bytes, document) ->
            thread { runCatching { repeat(WRITES) { store.saveDraft(bytes, document) } }.onFailure(failures::add) }
        }
        threads.forEach { it.join() }
        // Some file systems (Windows') refuse a replace while another is under way: a write may fail, but only as
        // an I/O error, and it leaves the draft as it was. (The app makes one change at a time; see the editor's
        // drafts.)
        assertTrue(failures.all { it is java.io.IOException }, failures.toString())
        // Whichever was written last, its music is with its own file.
        val draft = assertNotNull(store.draft())
        val i = pieces.indexOfFirst { it.second == draft.document }
        assertContentEquals(pieces[i].first, draft.bytes)
        // And no temporary files are left behind.
        assertEquals(listOf("draft.bin"), File(dir, "documents").list()?.sorted())
    }

    @Test
    fun `a draft's music and its file are replaced together, so a write cut short leaves the last pair`() {
        store.saveDraft("<first/>".toByteArray(), sonata)
        // A later draft, for another file, cut short while it was written: only its temporary file exists.
        File(dir, "documents/draft.bin.tmp").writeBytes("<second".toByteArray())
        val draft = assertNotNull(store.draft())
        assertContentEquals("<first/>".toByteArray(), draft.bytes)
        assertEquals(sonata, draft.document)
    }

    @Test
    fun `a draft kept as two files, before drafts were one, is still found, and cleared`() {
        File(dir, "documents").mkdirs()
        File(dir, "documents/draft.musicxml").writeText("<old/>")
        val info = listOf("name=Old.musicxml", "uri=content://files/2")
        File(dir, "documents/draft.properties").writeText(info.joinToString("\n"))
        val draft = assertNotNull(store.draft())
        assertContentEquals("<old/>".toByteArray(), draft.bytes)
        assertEquals(DocumentStore.Document("content://files/2", "Old.musicxml"), draft.document)
        store.clearDraft()
        assertNull(store.draft())
    }

    private companion object {
        const val WRITERS = 4
        const val WRITES = 50
    }
}
