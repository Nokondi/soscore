package org.soscore.app.library

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.soscore.layout.ScoreLayout
import org.soscore.render.ScoreThumbnail

/**
 * A score the user has opened or saved: where it is ([uri]), its file's [name], the score's [title] (blank if it
 * has none), when it was last opened or saved ([openedAt], in milliseconds since 1970), and a picture of its first
 * line, as a file in the app's storage, if one could be made.
 */
@Entity(tableName = "recent_files")
data class RecentFile(
    @PrimaryKey val uri: String,
    val name: String,
    val title: String,
    val openedAt: Long,
    val thumbnail: String?,
)

@Dao
interface RecentFileDao {
    /** The recent files, most recently opened first. */
    @Query("SELECT * FROM recent_files ORDER BY openedAt DESC LIMIT $MOST")
    fun all(): Flow<List<RecentFile>>

    @Query("SELECT * FROM recent_files WHERE uri = :uri")
    suspend fun find(uri: String): RecentFile?

    @Upsert
    suspend fun add(file: RecentFile)

    @Query("DELETE FROM recent_files WHERE uri = :uri")
    suspend fun remove(uri: String)

    companion object {
        /** The most recent files listed. */
        const val MOST = 60
    }
}

@Database(entities = [RecentFile::class], version = 1, exportSchema = false)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun recentFiles(): RecentFileDao
}

/**
 * The list of recent files, kept in the app's own storage: what the Library shows, and what the editor adds to as
 * files are opened and saved. Each has a thumbnail drawn when it's added.
 */
class RecentFiles(private val context: Context, private val dao: RecentFileDao) {
    /** The recent files, most recent first, as they change. */
    val all: Flow<List<RecentFile>> = dao.all()

    /** Adds the file at [uri], or moves it to the top, with a fresh thumbnail of [layout]. */
    suspend fun record(uri: String, name: String, title: String, layout: ScoreLayout) {
        val thumbnail = withContext(Dispatchers.Default) {
            runCatching { ScoreThumbnail.firstLine(context, layout, THUMBNAIL_WIDTH_PX) }.getOrNull()
        }
        val path = thumbnail?.let { withContext(Dispatchers.IO) { runCatching { save(it, uri) }.getOrNull() } }
        dao.add(RecentFile(uri, name, title, System.currentTimeMillis(), path))
    }

    /** Takes [file] off the list, and deletes its thumbnail. */
    suspend fun remove(file: RecentFile) {
        dao.remove(file.uri)
        file.thumbnail?.let { withContext(Dispatchers.IO) { File(it).delete() } }
    }

    private fun save(bitmap: Bitmap, uri: String): String {
        val dir = File(context.filesDir, "thumbnails").apply { mkdirs() }
        val file = File(dir, "${hash(uri)}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        return file.path
    }

    private fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        /** Thumbnails' width, in pixels: sharp enough for a card a few hundred dp wide. */
        private const val THUMBNAIL_WIDTH_PX = 720
        private const val PNG_QUALITY = 100

        @Volatile
        private var instance: RecentFiles? = null

        /** The app's one list of recent files: made again only for another app, as each test has its own. */
        fun of(context: Context): RecentFiles {
            val app = context.applicationContext
            return instance?.takeIf { it.context === app } ?: synchronized(this) {
                instance?.takeIf { it.context === app } ?: run {
                    val db = Room.databaseBuilder(app, LibraryDatabase::class.java, "library.db").build()
                    RecentFiles(app, db.recentFiles()).also { instance = it }
                }
            }
        }
    }
}
