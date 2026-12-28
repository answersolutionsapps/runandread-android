package com.answersolutions.runandread.data

import com.answersolutions.runandread.data.datasource.epubHtmlToText
import nl.siegmann.epublib.epub.EpubReader
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Reads a small EPUB3 built in memory through the same calls as EBookDataSource.extractEpubText,
 * to make sure the reader works with the dependencies we ship (no bundled kxml2).
 */
class EpubReadingTest {

    private fun chapter(title: String, type: String, text: String) = """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<head><title>$title</title></head>
<body><section epub:type="$type"><h2>$title</h2><p>$text</p></section></body>
</html>"""

    private fun epub(): ByteArray {
        val files = linkedMapOf(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to """<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>""",
            "OEBPS/content.opf" to """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:identifier id="id">test-book</dc:identifier>
<dc:title>Test Book</dc:title>
<dc:creator>Jane Doe</dc:creator>
<dc:language>en</dc:language>
</metadata>
<manifest>
<item id="copyright" href="copyright.xhtml" media-type="application/xhtml+xml"/>
<item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/>
<item id="c2" href="c2.xhtml" media-type="application/xhtml+xml"/>
</manifest>
<spine><itemref idref="copyright"/><itemref idref="c1"/><itemref idref="c2"/></spine>
</package>""",
            "OEBPS/copyright.xhtml" to chapter("Copyright", "copyright-page", "All rights reserved."),
            "OEBPS/c1.xhtml" to chapter("Chapter 1", "chapter", "First chapter text."),
            "OEBPS/c2.xhtml" to chapter("Chapter 2", "chapter", "Last chapter text.")
        )
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            files.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    @Test
    fun `chapters wrapped in section are imported and the copyright page is not`() {
        val book = EpubReader().readEpub(ByteArrayInputStream(epub()))

        val text = book.spine.spineReferences
            .map { epubHtmlToText(it.resource.reader.readText()) }
            .filter { it.isNotBlank() }

        assertEquals("Test Book", book.metadata.titles.firstOrNull())
        assertEquals(
            listOf("Chapter 1 First chapter text.", "Chapter 2 Last chapter text."),
            text
        )
    }
}
