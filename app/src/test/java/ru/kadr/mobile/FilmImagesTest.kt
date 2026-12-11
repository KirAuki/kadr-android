package ru.kadr.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class FilmImagesTest {
    @Test fun parsesPathsAndKeysThemByAppId() {
        val images = FilmImages.read("1\tabc\tdef\n2\t\tonlyBackdrop\nbroken\n3\tonlyPoster\n".byteInputStream())
        assertEquals("abc", images.poster(IMPORT_OFFSET + 1))
        assertEquals("def", images.backdrop(IMPORT_OFFSET + 1))
        assertNull(images.poster(IMPORT_OFFSET + 2))
        assertEquals("onlyBackdrop", images.backdrop(IMPORT_OFFSET + 2))
        assertEquals("onlyPoster", images.poster(IMPORT_OFFSET + 3))
        assertNull(images.backdrop(IMPORT_OFFSET + 3))
        assertNull(images.poster(1))
    }

    /** The bundled asset covers the catalogue (research/experiments/2026-12-11-tmdb-posters.md) with clean paths. */
    @Test fun bundledAssetCoversTheCatalogue() {
        val asset = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }.resolve(FilmImages.ASSET)
        val lines = asset.readLines().filter { it.isNotEmpty() }
        val path = Regex("[A-Za-z0-9]*")
        for (line in lines) {
            val parts = line.split('\t')
            assertEquals(line, 3, parts.size)
            assertTrue(line, parts.drop(1).all(path::matches))
        }
        val images = asset.inputStream().use(FilmImages::read)
        assertTrue(lines.size >= 11_000)
        assertEquals("sP3GaLR1kRz0Fj5exKJmYKvIYzz", images.poster(IMPORT_OFFSET + 4226))
    }
}
