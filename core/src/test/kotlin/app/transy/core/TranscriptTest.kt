package app.transy.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptTest {
    private fun word(text: String, start: Long, join: Boolean = false) = Word(text, start, start + 300, join)

    @Test
    fun splitsAtSentenceEndsPausesAndParagraphBreaks() {
        val words = listOf(
            word("We", 0), word("agree.", 400),
            word("Next", 800), word("\n\n", 1100), word("topic", 1200),
            word("later", 5000),
        )
        assertEquals(listOf("We agree.", "Next", "topic", "later"), segmentsOf(words).map { it.text })
        assertEquals(0L, segmentsOf(words).first().startMs)
        assertEquals(700L, segmentsOf(words).first().endMs)
    }

    @Test
    fun joinsWordsWrittenWithoutSpaces() {
        assertEquals("中文 ok", listOf(word("中", 0), word("文", 100, join = true), word("ok", 200)).joinText())
    }

    @Test
    fun breaksVeryLongRunsWithoutPunctuation() {
        val segments = segmentsOf(List(100) { word("회의에서", it * 310L) })
        assert(segments.size > 1 && segments.all { it.text.length <= 205 })
    }

    @Test
    fun emptyInputGivesNoSegments() = assertEquals(emptyList<Segment>(), segmentsOf(emptyList()))
}
