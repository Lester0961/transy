package app.transy.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import app.transy.core.PEAK_COUNT
import app.transy.core.Segment
import app.transy.core.Word
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

enum class RecordingState { RECORDING, FINALIZING, READY, FAILED }

@Entity
data class Recording(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val language: String,
    val createdAt: Long,
    val durationMs: Long = 0,
    /** Raw `.pcm` until the recording has been finalized, then `.m4a`. */
    val audioPath: String = "",
    val state: RecordingState = RecordingState.RECORDING,
)

@Entity(
    tableName = "segment",
    foreignKeys = [ForeignKey(Recording::class, ["id"], ["recordingId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("recordingId")],
)
data class SegmentRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recordingId: Long,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val wordsJson: String,
    val edited: Boolean = false,
)

/** A row of the home list. [preview] is the first sentence of the transcript. */
data class RecordingSummary(@Embedded val recording: Recording, val preview: String?)

@Dao
abstract class LibraryDao {
    @Insert
    abstract suspend fun insert(recording: Recording): Long

    @Query("SELECT * FROM Recording ORDER BY createdAt DESC")
    abstract fun recordings(): Flow<List<Recording>>

    @Query(
        "SELECT Recording.*, (SELECT text FROM segment WHERE recordingId = Recording.id ORDER BY startMs, id LIMIT 1) " +
            "AS preview FROM Recording WHERE state != 'RECORDING' ORDER BY createdAt DESC",
    )
    abstract fun summaries(): Flow<List<RecordingSummary>>

    @Query("SELECT * FROM Recording WHERE id = :id")
    abstract fun recording(id: Long): Flow<Recording?>

    @Query("SELECT * FROM Recording WHERE id = :id")
    abstract suspend fun find(id: Long): Recording?

    @Query("SELECT id FROM Recording WHERE state IN ('RECORDING', 'FINALIZING') AND createdAt < :before")
    abstract suspend fun unfinished(before: Long): List<Long>

    @Query("UPDATE Recording SET state = :state WHERE id = :id")
    abstract suspend fun setState(id: Long, state: RecordingState)

    @Query("UPDATE Recording SET audioPath = :path WHERE id = :id")
    abstract suspend fun setAudio(id: Long, path: String)

    @Query("UPDATE Recording SET durationMs = :durationMs WHERE id = :id")
    abstract suspend fun setDuration(id: Long, durationMs: Long)

    @Query("UPDATE Recording SET title = :title WHERE id = :id")
    abstract suspend fun rename(id: Long, title: String)

    @Query("DELETE FROM Recording WHERE id = :id")
    abstract suspend fun deleteRecording(id: Long)

    @Query("SELECT * FROM segment WHERE recordingId = :recordingId ORDER BY startMs, id")
    abstract fun segments(recordingId: Long): Flow<List<SegmentRow>>

    @Query("DELETE FROM segment WHERE recordingId = :recordingId")
    abstract suspend fun deleteSegments(recordingId: Long)

    @Insert
    abstract suspend fun insertSegments(rows: List<SegmentRow>)

    @Transaction
    open suspend fun replaceSegments(recordingId: Long, rows: List<SegmentRow>) {
        deleteSegments(recordingId)
        insertSegments(rows)
    }
}

@Database(entities = [Recording::class, SegmentRow::class], version = 1, exportSchema = false)
abstract class TransyDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
}

/** Recordings with their audio files and transcripts. */
class Library(private val dao: LibraryDao, private val directory: File) {
    val recordings: Flow<List<Recording>> = dao.recordings()

    val summaries: Flow<List<RecordingSummary>> = dao.summaries()

    fun recording(id: Long): Flow<Recording?> = dao.recording(id)

    fun segments(id: Long): Flow<List<Segment>> = dao.segments(id).map { rows -> rows.map { it.toSegment() } }

    suspend fun find(id: Long) = dao.find(id)

    suspend fun unfinished(before: Long) = dao.unfinished(before)

    suspend fun create(language: String, now: Long = System.currentTimeMillis()): Recording {
        val title = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(now))
        val recording = Recording(title = title, language = language, createdAt = now)
        val id = dao.insert(recording)
        val path = File(directory, "$id.pcm").absolutePath
        dao.setAudio(id, path)
        return recording.copy(id = id, audioPath = path)
    }

    suspend fun setState(id: Long, state: RecordingState) = dao.setState(id, state)

    suspend fun setAudio(id: Long, path: String) = dao.setAudio(id, path)

    suspend fun setDuration(id: Long, durationMs: Long) = dao.setDuration(id, durationMs)

    suspend fun rename(id: Long, title: String) = dao.rename(id, title)

    suspend fun replaceTranscript(id: Long, segments: List<Segment>) = dao.replaceSegments(
        id, segments.map { SegmentRow(0, id, it.startMs, it.endMs, it.text, it.words.toJson(), it.edited) })

    fun savePeaks(id: Long, peaks: ByteArray) = File(directory, "$id.peaks").writeBytes(peaks)

    /** The waveform, or null for a recording that has none or whose file is damaged. */
    fun peaks(id: Long): ByteArray? =
        File(directory, "$id.peaks").takeIf { it.length() == PEAK_COUNT.toLong() }?.readBytes()

    suspend fun delete(id: Long) {
        dao.deleteRecording(id)
        for (extension in listOf("pcm", "m4a", "peaks")) File(directory, "$id.$extension").delete()
    }

    companion object {
        fun open(context: Context): Library {
            val database = Room.databaseBuilder(context, TransyDatabase::class.java, "transy.db").build()
            return Library(database.dao(), File(context.filesDir, "recordings"))
        }
    }
}

private fun SegmentRow.toSegment(): Segment {
    val array = JSONArray(wordsJson)
    val words = List(array.length()) {
        val w = array.getJSONObject(it)
        Word(w.getString("t"), w.getLong("s"), w.getLong("e"), w.optBoolean("j"))
    }
    return Segment(id, startMs, endMs, text, words, edited)
}

private fun List<Word>.toJson(): String = JSONArray().also { array ->
    for (w in this) array.put(JSONObject().put("t", w.text).put("s", w.startMs).put("e", w.endMs).put("j", w.join))
}.toString()
