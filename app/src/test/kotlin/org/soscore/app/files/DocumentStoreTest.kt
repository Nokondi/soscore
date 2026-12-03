package org.soscore.app.files

import java.io.File
import java.nio.file.Files
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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
    }
}
