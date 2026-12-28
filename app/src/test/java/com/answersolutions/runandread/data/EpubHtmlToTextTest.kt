package com.answersolutions.runandread.data

import com.answersolutions.runandread.data.datasource.epubHtmlToText
import org.junit.Assert.assertEquals
import org.junit.Test

class EpubHtmlToTextTest {

    private fun page(body: String) =
        """<html xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Book title</title></head><body>$body</body></html>"""

    @Test
    fun `chapter text inside a section element is kept`() {
        val html = page("""<section epub:type="chapter"><h2>Chapter I</h2><p>Call me Ishmael.</p></section>""")

        assertEquals("Chapter I Call me Ishmael.", epubHtmlToText(html))
    }

    @Test
    fun `the document title is not read aloud`() {
        assertEquals("Hello.", epubHtmlToText(page("<p>Hello.</p>")))
    }

    @Test
    fun `front and back matter marked with epub type is removed`() {
        val html = page(
            """<section epub:type="copyright-page"><p>All rights reserved.</p></section>""" +
                    """<section epub:type="bodymatter chapter"><p>Real text.</p></section>""" +
                    """<section epub:type="backmatter endnotes"><p>1. A note.</p></section>"""
        )

        assertEquals("Real text.", epubHtmlToText(html))
    }

    @Test
    fun `plain html without sections still works`() {
        assertEquals("One Two", epubHtmlToText("<p>One</p><p>Two</p>"))
    }
}
