package org.soscore.app.files

import java.io.File
import java.io.IOException
import java.util.Properties

/**
 * What soscore keeps between runs, in its own storage ([dir]): the last file the user had open, to reopen it, and a
 * draft of a score with unsaved changes, to recover it after the app was closed or crashed. Each is written to a
 * temporary file first and then renamed over the old one, so a crash while writing leaves the last good copy.
 * Runs on whichever thread calls it, so callers keep it off the main thread.
 */
class DocumentStore(private val dir: File) {
    /**
     * A score's file, as kept: [uri] to reopen and save it to (null for a score never saved), its [name], whether
     * it's [compressed], and whether it has content soscore can't show, which saving over it drops ([dropsContent]).
     */
    data class Document(
        val uri: String?,
        val name: String,
        val compressed: Boolean = false,
        val dropsContent: Boolean = false,
    )

    /** A draft: the score with unsaved changes, as MusicXML, and the file it belongs to. */
    class Draft(val bytes: ByteArray, val document: Document)

    private val draftScore get() = File(dir, "draft.musicxml")
    private val draftInfo get() = File(dir, "draft.properties")
    private val last get() = File(dir, "last.properties")

    /** Keeps [bytes], MusicXML of a score with unsaved changes, as the draft of [document]. */
    fun saveDraft(bytes: ByteArray, document: Document) {
        dir.mkdirs()
        replace(draftScore, bytes)
        replace(draftInfo, document.toProperties())
    }

    /** The draft, if there's one, and it can be read. */
    fun draft(): Draft? {
        val document = read(draftInfo) ?: return null
        val bytes = runCatching { draftScore.readBytes() }.getOrNull() ?: return null
        return Draft(bytes, document)
    }

    /** Forgets the draft: its changes were saved, or let go. */
    fun clearDraft() {
        draftScore.delete()
        draftInfo.delete()
    }

    /** Remembers [document] as the file open, to reopen next time; or forgets it, if null. */
    fun rememberDocument(document: Document?) {
        if (document?.uri == null) {
            last.delete()
        } else {
            dir.mkdirs()
            replace(last, document.toProperties())
        }
    }

    /** The file that was open last time, if one was. */
    fun lastDocument(): Document? = read(last)

    private fun Document.toProperties(): ByteArray {
        val p = Properties()
        uri?.let { p.setProperty(URI, it) }
        p.setProperty(NAME, name)
        p.setProperty(COMPRESSED, compressed.toString())
        p.setProperty(DROPS_CONTENT, dropsContent.toString())
        return java.io.ByteArrayOutputStream().also { p.store(it, null) }.toByteArray()
    }

    private fun read(file: File): Document? {
        val p = Properties()
        val loaded = runCatching { file.inputStream().use { p.load(it) } }.isSuccess
        val name = p.getProperty(NAME)?.takeIf { loaded } ?: return null
        return Document(
            p.getProperty(URI),
            name,
            p.getProperty(COMPRESSED).toBoolean(),
            p.getProperty(DROPS_CONTENT).toBoolean(),
        )
    }

    /** Writes [bytes] to [file] by way of a temporary file, renamed over it, so it's never half written. */
    private fun replace(file: File, bytes: ByteArray) {
        val temporary = File(file.parentFile, file.name + ".tmp")
        temporary.writeBytes(bytes)
        if (!temporary.renameTo(file)) {
            file.delete()
            if (!temporary.renameTo(file)) throw IOException("Couldn't keep ${file.name}")
        }
    }

    private companion object {
        const val URI = "uri"
        const val NAME = "name"
        const val COMPRESSED = "compressed"
        const val DROPS_CONTENT = "dropsContent"
    }
}
