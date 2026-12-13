package sonora.multiroom.mobile.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SseParserTest {
    private fun events(vararg lines: String): List<SseEvent> {
        val parser = SseParser()
        return lines.mapNotNull(parser::feed)
    }

    @Test
    fun aBlankLineEndsAnEventWithOrWithoutASpaceAfterTheColon() {
        assertEquals(listOf(SseEvent("a.b", "{}")), events("event:a.b", "data:{}", ""))
        assertEquals(listOf(SseEvent("a.b", "{}")), events("event: a.b", "data: {}", ""))
    }

    @Test
    fun onlyOneLeadingSpaceIsDropped() {
        assertEquals(listOf(SseEvent("e", " x")), events("event:e", "data:  x", ""))
    }

    @Test
    fun severalDataLinesAreJoinedWithANewline() {
        assertEquals(listOf(SseEvent("e", "one\ntwo")), events("event:e", "data:one", "data:two", ""))
    }

    @Test
    fun theParserStartsAfreshAfterEachEvent() {
        assertEquals(
            listOf(SseEvent("first", "1"), SseEvent("second", "2")),
            events("event:first", "data:1", "", "event:second", "data:2", ""),
        )
    }

    @Test
    fun commentsAndIdLinesProduceNothing() {
        val parser = SseParser()
        assertNull(parser.feed(":keep-alive"))
        assertNull(parser.feed("id:7"))
        assertNull(parser.feed(""))
        assertEquals(
            listOf(SseEvent("e", "1")),
            events(":hello", "event:e", "id:2", ":keep-alive", "data:1", ""),
        )
    }

    @Test
    fun aBlockWithoutAnEventProducesNothingAndLeavesNoDataBehind() {
        assertEquals(listOf(SseEvent("e", "2")), events("data:1", "", "event:e", "data:2", ""))
    }
}
