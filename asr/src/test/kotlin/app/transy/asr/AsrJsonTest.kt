package app.transy.asr

import app.transy.core.Word
import org.junit.Assert.assertEquals
import org.junit.Test

class AsrJsonTest {
    @Test
    fun parsesEveryEventType() {
        val json = """[
            {"type":"commit","words":[{"text":"Hello,","start":0.52,"end":0.90}]},
            {"type":"replace","words":[{"text":"회의","start":1.00,"end":1.40}]},
            {"type":"partial","open":[{"text":"a","start":2.00,"end":2.10}],"tail":[{"text":"b","start":2.20,"end":2.30,"join":true}]},
            {"type":"eou","at":3.10,"p":0.930}
        ]"""

        assertEquals(
            listOf(
                AsrEvent.Commit(listOf(Word("Hello,", 520, 900))),
                AsrEvent.Replace(listOf(Word("회의", 1000, 1400))),
                AsrEvent.Partial(listOf(Word("a", 2000, 2100), Word("b", 2200, 2300, join = true))),
                AsrEvent.EndOfTurn(3100, 0.93f),
            ),
            AsrJson.events(json),
        )
    }

    @Test
    fun parsesEscapedTextAndSkipsUnknownEvents() {
        assertEquals(listOf(Word("say \"hi\"\n", 0, 10)), AsrJson.words("""[{"text":"say \"hi\"\n","start":0,"end":0.01}]"""))
        assertEquals(emptyList<AsrEvent>(), AsrJson.events("""[{"type":"later-version"}]"""))
    }
}
