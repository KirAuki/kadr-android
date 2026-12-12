package ru.kadr.mobile

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FilterInputStream

class ReadExactlyTest {
    private val data = ByteArray(200_003) { (it * 31).toByte() }

    @Test fun streamThatReportsItsLengthIsReadIntoOneArray() {
        assertArrayEquals(data, ByteArrayInputStream(data).readExactly())
    }

    @Test fun streamThatUnderreportsIsStillReadWhole() {
        val shy = object : FilterInputStream(ByteArrayInputStream(data)) { override fun available() = 0 }
        assertArrayEquals(data, shy.readExactly())
    }

    @Test fun emptyAndExactlyBufferSizedStreams() {
        assertArrayEquals(ByteArray(0), ByteArrayInputStream(ByteArray(0)).readExactly())
        val exact = ByteArray(1 shl 16) { it.toByte() }
        val shy = object : FilterInputStream(ByteArrayInputStream(exact)) { override fun available() = 0 }
        assertArrayEquals(exact, shy.readExactly())
    }
}
