package org.soscore.musicxml

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Compressed MusicXML (`.mxl`): a zip holding the score, plus `META-INF/container.xml` naming which file
 * in it is the score.
 */
internal object Mxl {
    const val MIME_TYPE = "application/vnd.recordare.musicxml"
    private const val CONTAINER = "META-INF/container.xml"
    private const val SCORE = "score.musicxml"

    /** The first bytes of every zip file ("PK\u0003\u0004"). */
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

    /** At most this many files in an archive; a real .mxl holds a handful. */
    private const val MAX_ENTRIES = 1000

    fun isZip(head: ByteArray): Boolean = head.size >= ZIP_MAGIC.size && head.take(ZIP_MAGIC.size) == ZIP_MAGIC.toList()

    /**
     * The score file's bytes from an .mxl archive. Unzipped contents are limited to [maxBytes] in total, so a
     * small file can't unpack into something that runs the device out of memory.
     */
    fun scoreBytes(input: InputStream, maxBytes: Long): ByteArray {
        val files = unzip(input, maxBytes)
        val path = files[CONTAINER]?.let(::rootFile)
            // No container: an old or hand-made archive. Use the one score-like file outside META-INF.
            ?: files.keys.firstOrNull {
                !it.startsWith("META-INF/") && (it.endsWith(".xml") || it.endsWith(".musicxml"))
            }
        return path?.let(files::get) ?: throw MusicXmlException("This compressed MusicXML file has no score in it.")
    }

    /** What's left of the limits on unpacking one archive. */
    private class Budget(var bytes: Long, var entries: Int = MAX_ENTRIES) {
        fun spend(n: Int) {
            bytes -= n
            if (bytes < 0) throw MusicXmlException(TOO_LARGE)
        }

        fun takeEntry() {
            entries -= 1
            if (entries < 0) throw MusicXmlException(TOO_LARGE)
        }
    }

    private fun unzip(input: InputStream, maxBytes: Long): Map<String, ByteArray> {
        val files = LinkedHashMap<String, ByteArray>()
        val budget = Budget(maxBytes)
        try {
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        budget.takeEntry()
                        files[entry.name] = readWithin(zip, budget)
                    }
                    entry = zip.nextEntry
                }
            }
        } catch (e: ZipException) {
            throw MusicXmlException("The compressed file is damaged.", e)
        }
        if (files.isEmpty()) throw MusicXmlException("The compressed file is damaged or empty.")
        return files
    }

    /** Reads the rest of [input], stopping with an error if it goes over [budget]. */
    private fun readWithin(input: InputStream, budget: Budget): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        var n = input.read(buffer)
        while (n >= 0) {
            budget.spend(n)
            out.write(buffer, 0, n)
            n = input.read(buffer)
        }
        return out.toByteArray()
    }

    /** The path of the score in `container.xml`: the first MusicXML root file listed. */
    private fun rootFile(container: ByteArray): String? = try {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(container.inputStream(), null)
        var found: String? = null
        while (found == null && parser.next() != XmlPullParser.END_DOCUMENT) {
            val isRoot = parser.eventType == XmlPullParser.START_TAG && parser.name == "rootfile"
            val type = if (isRoot) parser.getAttributeValue(null, "media-type") else null
            if (isRoot &&
                (type == null || type == "$MIME_TYPE+xml")
            ) {
                found = parser.getAttributeValue(null, "full-path")
            }
        }
        found
    } catch (e: XmlPullParserException) {
        throw MusicXmlException("The compressed file's list of contents is damaged.", e)
    } catch (e: IOException) {
        throw MusicXmlException("The compressed file couldn't be read.", e)
    }

    /**
     * Writes [score] (uncompressed MusicXML, written by [writeScore]) as an .mxl archive. As the MusicXML 4.0
     * spec asks, the first entry is an uncompressed `mimetype` file, so other apps can identify it.
     */
    fun write(output: OutputStream, writeScore: (OutputStream) -> Unit) {
        val zip = ZipOutputStream(output)
        val mimetype = MIME_TYPE.toByteArray(Charsets.US_ASCII)
        zip.putNextEntry(
            ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimetype.size.toLong()
                crc = CRC32().apply { update(mimetype) }.value
            },
        )
        zip.write(mimetype)
        zip.closeEntry()

        zip.putNextEntry(ZipEntry(CONTAINER))
        zip.write(containerXml().toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        zip.putNextEntry(ZipEntry(SCORE))
        // The score writer flushes but mustn't close the zip, so give it a stream that ignores close().
        writeScore(object : OutputStream() {
            override fun write(b: Int) = zip.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = zip.write(b, off, len)
        })
        zip.closeEntry()
        zip.finish()
        zip.flush()
    }

    private fun containerXml() = """
        <?xml version="1.0" encoding="UTF-8"?>
        <container>
          <rootfiles>
            <rootfile full-path="$SCORE" media-type="$MIME_TYPE+xml"/>
          </rootfiles>
        </container>
    """.trimIndent() + "\n"

    private const val BUFFER_SIZE = 8192
    private const val TOO_LARGE = "This compressed file unpacks to more than SOScore can open."
}
