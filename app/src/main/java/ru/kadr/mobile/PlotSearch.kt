package ru.kadr.mobile

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.ln

const val PLOT_INDEX_ASSET = "plot-index.bin"
private const val K1 = 1.2
private const val B = 0.75

/**
 * BM25 over the shipped plots (research/build_search_index.py). Words are runs of letters and digits, lower-cased,
 * ё as е, cut to [stem] characters. Postings stay packed in [data] and are decoded only for the words of a query.
 */
class PlotSearch private constructor(private val stem: Int, private val ids: IntArray, private val lengths: IntArray,
                                     private val offsets: Map<String, Int>, private val data: ByteArray) {
    private val average = lengths.average()

    /** Words of [text] as the index stores them. */
    fun words(text: String): List<String> = plotWords(text, stem)

    /** Up to [count] MovieLens IDs (without [IMPORT_OFFSET]) by descending score, ties by index order. */
    fun search(query: String, count: Int = 20): List<Pair<Int, Double>> {
        val scores = HashMap<Int, Double>()
        val n = ids.size
        for (word in words(query).toSortedSet()) {
            var pos = offsets[word] ?: continue
            var df = 0; var shift = 0
            while (true) { val b = data[pos++].toInt() and 0xFF; df = df or ((b and 0x7F) shl shift); shift += 7; if (b < 0x80) break }
            val idf = ln(1 + (n - df + 0.5) / (df + 0.5))
            var doc = 0
            repeat(df) {
                var delta = 0; shift = 0
                while (true) { val b = data[pos++].toInt() and 0xFF; delta = delta or ((b and 0x7F) shl shift); shift += 7; if (b < 0x80) break }
                doc += delta
                val c = (data[pos++].toInt() and 0xFF).toDouble()
                val norm = 1 - B + B * lengths[doc] / average
                scores[doc] = (scores[doc] ?: 0.0) + idf * c * (K1 + 1) / (c + K1 * norm)
            }
        }
        return scores.entries.sortedWith(compareByDescending<Map.Entry<Int, Double>> { it.value }.thenBy { it.key })
            .take(count).map { ids[it.key] to it.value }
    }

    companion object {
        fun read(input: InputStream): PlotSearch {
            val bytes = input.readBytes()
            val head = DataInputStream(bytes.inputStream())
            val magic = ByteArray(4).also(head::readFully)
            require(String(magic, Charsets.US_ASCII) == "KPS1") { "Неизвестный формат индекса сюжетов" }
            val stem = head.readUnsignedByte()
            val films = head.readInt()
            require(films in 0..MAX_FILMS)
            val ids = IntArray(films) { head.readInt() }
            val lengths = IntArray(films) { head.readUnsignedShort() }
            val stems = head.readInt()
            var pos = 4 + 1 + 4 + films * 6 + 4
            val offsets = HashMap<String, Int>(stems * 2)
            repeat(stems) {
                val size = bytes[pos].toInt() and 0xFF
                val word = String(bytes, pos + 1, size, Charsets.UTF_8)
                pos += 1 + size
                offsets[word] = pos
                // Skip the postings: varint count, then varint delta and one count byte per film.
                var df = 0; var shift = 0
                while (true) { val b = bytes[pos++].toInt() and 0xFF; df = df or ((b and 0x7F) shl shift); shift += 7; if (b < 0x80) break }
                repeat(df) { while (bytes[pos++].toInt() and 0x80 != 0) Unit; pos++ }
            }
            require(pos == bytes.size) { "Индекс сюжетов повреждён" }
            return PlotSearch(stem, ids, lengths, offsets, bytes)
        }

        private const val MAX_FILMS = 200_000
    }
}

/** Mirrors words() in research/build_search_index.py. */
internal fun plotWords(text: String, stem: Int): List<String> {
    val out = ArrayList<String>()
    val current = StringBuilder()
    for (ch in text.lowercase().replace('ё', 'е') + " ") {
        if (ch.isLetter() || ch.isDigit()) current.append(ch)
        else if (current.isNotEmpty()) {
            out += current.toString().take(stem)
            current.setLength(0)
        }
    }
    return out
}
