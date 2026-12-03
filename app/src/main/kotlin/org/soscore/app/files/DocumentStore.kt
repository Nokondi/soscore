package org.soscore.app.files

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/**
 * What soscore keeps between runs, in its own storage ([dir]): the last file the user had open, to reopen it, and a
 * draft of a score with unsaved changes, to recover it after the app was closed or crashed. Each is one file, written
 * to a temporary file first, flushed to storage, and then renamed over the old one, so a crash while writing leaves
 * the last good copy. A draft's music and the file it belongs to are in that one file, so they're replaced together:
 * kept apart, a crash between the two could pair new music with the previous file, and saving would then write it
 * over that file.
 * Runs on whichever thread calls it, so callers keep it off the main thread, and make one change at a time (the
 * editor's drafts go through one writer).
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

    private val draftFile get() = File(dir, "draft.bin")
    private val last get() = File(dir, "last.properties")

    // Drafts as kept before they were one file, still read so that one isn't lost when the app is updated.
    private val oldDraftScore get() = File(dir, "draft.musicxml")
    private val oldDraftInfo get() = File(dir, "draft.properties")

    /** Keeps [bytes], MusicXML of a score with unsaved changes, as the draft of [document]. */
    fun saveDraft(bytes: ByteArray, document: Document) {
        dir.mkdirs()
        val info = document.toProperties()
        val out = ByteArrayOutputStream(HEADER + info.size + bytes.size)
        DataOutputStream(out).use {
            it.writeInt(DRAFT_FORMAT)
            it.writeInt(info.size)
            it.write(info)
            it.write(bytes)
        }
        replace(draftFile, out.toByteArray())
    }

    /** The draft, if there's one, and it can be read. */
    fun draft(): Draft? {
        if (!draftFile.exists()) return oldDraft()
        val all = runCatching { draftFile.readBytes() }.getOrNull() ?: return null
        if (all.size < HEADER) return null
        val header = DataInputStream(all.inputStream())
        if (header.readInt() != DRAFT_FORMAT) return null
        val infoSize = header.readInt()
        if (infoSize < 0 || infoSize > all.size - HEADER) return null
        val document = parse(all.copyOfRange(HEADER, HEADER + infoSize)) ?: return null
        return Draft(all.copyOfRange(HEADER + infoSize, all.size), document)
    }

    private fun oldDraft(): Draft? {
        val document = runCatching { oldDraftInfo.readBytes() }.getOrNull()?.let(::parse) ?: return null
        val bytes = runCatching { oldDraftScore.readBytes() }.getOrNull() ?: return null
        return Draft(bytes, document)
    }

    /** Forgets the draft: its changes were saved, or let go. */
    fun clearDraft() {
        draftFile.delete()
        oldDraftScore.delete()
        oldDraftInfo.delete()
        // Temporary files left by writes a crash cut short.
        dir.listFiles { f -> f.name.endsWith(TEMPORARY) }?.forEach { it.delete() }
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
    fun lastDocument(): Document? = runCatching { last.readBytes() }.getOrNull()?.let(::parse)

    private fun Document.toProperties(): ByteArray {
        val p = Properties()
        uri?.let { p.setProperty(URI, it) }
        p.setProperty(NAME, name)
        p.setProperty(COMPRESSED, compressed.toString())
        p.setProperty(DROPS_CONTENT, dropsContent.toString())
        return ByteArrayOutputStream().also { p.store(it, null) }.toByteArray()
    }

    private fun parse(bytes: ByteArray): Document? {
        val p = Properties()
        val loaded = runCatching { p.load(bytes.inputStream()) }.isSuccess
        val name = p.getProperty(NAME)?.takeIf { loaded } ?: return null
        return Document(
            p.getProperty(URI),
            name,
            p.getProperty(COMPRESSED).toBoolean(),
            p.getProperty(DROPS_CONTENT).toBoolean(),
        )
    }

    /**
     * Writes [bytes] to [file] by way of a temporary file of its own, flushed to storage and then moved over it in one
     * step, so it's never half written, even if the power goes, and the old copy stays until the new one is whole.
     */
    private fun replace(file: File, bytes: ByteArray) {
        val temporary = File.createTempFile(file.name + ".", TEMPORARY, file.parentFile)
        try {
            FileOutputStream(temporary).use {
                it.write(bytes)
                it.fd.sync()
            }
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            temporary.delete()
        }
    }

    private companion object {
        const val URI = "uri"
        const val NAME = "name"
        const val COMPRESSED = "compressed"
        const val DROPS_CONTENT = "dropsContent"

        /** The draft file's layout: this number, the length of the file's details, the details, then the music. */
        const val DRAFT_FORMAT = 1
        const val HEADER = 8

        const val TEMPORARY = ".tmp"
    }
}
