package sonora.multiroom.mobile.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class SharedLinkTest {
    private fun link(text: String) = SharedLink(text, explicit = true)
    private fun plain(text: String) = SharedLink(text, explicit = false)

    @Test
    fun aTitleThenALinkGivesTheLinkOnly() {
        assertEquals(
            link("https://soundcloud.com/forss/flickermood"),
            extractSharedLink("Flickermood by Forss https://soundcloud.com/forss/flickermood"),
        )
    }

    @Test
    fun severalLinksGiveTheFirst() {
        assertEquals(link("http://a.example/1"), extractSharedLink("http://a.example/1 https://b.example/2"))
    }

    @Test
    fun theSchemeCountsInAnyCase() {
        assertEquals(link("HTTPS://Youtu.be/abc"), extractSharedLink("see HTTPS://Youtu.be/abc"))
    }

    @Test
    fun theSentencesPunctuationIsNotPartOfTheLink() {
        assertEquals(link("https://youtu.be/abc"), extractSharedLink("…see https://youtu.be/abc)."))
        assertEquals(link("https://youtu.be/abc"), extractSharedLink("https://youtu.be/abc.,;:..."))
        assertEquals(link("https://x.org/a"), extractSharedLink("(see https://x.org/a)."))
        assertEquals(link("https://x.org/a"), extractSharedLink("[https://x.org/a]"))
        assertEquals(link("https://x.org/a"), extractSharedLink("{https://x.org/a};"))
    }

    @Test
    fun aClosingBracketWithItsOpeningOneStaysInTheAddress() {
        val wiki = "https://en.wikipedia.org/wiki/Foo_(bar)"
        assertEquals(link(wiki), extractSharedLink(wiki))
        assertEquals(link(wiki), extractSharedLink("(see $wiki)."))
        assertEquals(link("https://x.org/a[1]"), extractSharedLink("https://x.org/a[1]"))
    }

    @Test
    fun anAddressEndsAtASpaceATabOrALineBreak() {
        for (separator in listOf(" ", "\t", "\n", "\r\n")) {
            assertEquals(link("https://x.org/a"), extractSharedLink("https://x.org/a${separator}tail"), separator)
        }
    }

    @Test
    fun withoutAnHttpAddressItIsTheWholeTextTrimmed() {
        assertEquals(plain("plain words"), extractSharedLink("  plain words \n"))
        assertEquals(plain("youtu.be/abc"), extractSharedLink("youtu.be/abc"))
        assertEquals(plain("someone@example.com"), extractSharedLink("someone@example.com"))
        assertEquals(plain("ftp://x.org/a"), extractSharedLink("ftp://x.org/a"))
    }

    @Test
    fun emptyOrBlankTextIsEmpty() {
        assertEquals(plain(""), extractSharedLink(""))
        assertEquals(plain(""), extractSharedLink(" \n\t "))
    }

    @Test
    fun nothingInsideTheAddressIsRewritten() {
        val address = "https://youtu.be/abc?si=Xy_1&utm_source=x#t=10"
        assertEquals(link(address), extractSharedLink("Title\n$address"))
    }
}
