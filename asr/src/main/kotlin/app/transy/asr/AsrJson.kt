package app.transy.asr

import app.transy.core.Word
import kotlin.math.roundToLong
import org.json.JSONArray
import org.json.JSONObject

/** Parses the JSON that TinyASR returns. Times arrive in seconds. */
internal object AsrJson {
    fun events(json: String): List<AsrEvent> = JSONArray(json).objects().mapNotNull { event ->
        when (event.getString("type")) {
            "commit" -> AsrEvent.Commit(words(event.getJSONArray("words")))
            "replace" -> AsrEvent.Replace(words(event.getJSONArray("words")))
            "partial" -> AsrEvent.Partial(words(event.getJSONArray("open")) + words(event.getJSONArray("tail")))
            "eou" -> AsrEvent.EndOfTurn(millis(event.getDouble("at")), event.getDouble("p").toFloat())
            else -> null
        }
    }

    fun words(json: String): List<Word> = words(JSONArray(json))

    private fun words(array: JSONArray): List<Word> = array.objects().map {
        Word(it.getString("text"), millis(it.getDouble("start")), millis(it.getDouble("end")), it.optBoolean("join"))
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

    private fun millis(seconds: Double) = (seconds * 1000).roundToLong()
}
