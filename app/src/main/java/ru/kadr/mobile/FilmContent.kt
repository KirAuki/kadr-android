package ru.kadr.mobile

import java.io.InputStream
import java.nio.ByteBuffer

const val CONTENT_ASSET = "film-content.bin"

/**
 * The whole stream in one array. An asset stream reports its full unpacked length in available(), so the array is
 * allocated once at the right size; readBytes() would fill a ByteArrayOutputStream and then copy it (twice the memory).
 * The array still grows if a stream reports less than it holds.
 */
internal fun InputStream.readExactly(): ByteArray {
    var buffer = ByteArray(maxOf(available(), 1 shl 16))
    var size = 0
    while (true) {
        if (size == buffer.size) {
            val next = read()
            if (next < 0) break
            buffer = buffer.copyOf(buffer.size * 2)
            buffer[size++] = next.toByte()
        }
        val read = read(buffer, size, buffer.size - size)
        if (read < 0) break
        size += read
    }
    return if (size == buffer.size) buffer else buffer.copyOf(size)
}

/** What the app keeps of one film's facts. */
internal class FactRow(val title: String, val countries: List<String>, val minutes: Int?, val people: List<Credit>,
                       val topics: List<String>)

/**
 * The bundled catalogue, packed at build time by research/pack-content.mjs: films and co-rating edges of the MovieLens
 * package, facts, training rating histograms and content edges. Reading it takes a fraction of parsing JSON or querying
 * Room (research/experiments/2026-12-10-startup-breakdown.md). [version] identifies the package (the catalogue version
 * in settings); facts and histograms belong to it. [movies] and [neighbors] use app IDs ([IMPORT_OFFSET] added),
 * [facts], [votes] and the content edges MovieLens IDs.
 */
internal class FilmContent(val version: String, val similarVersion: String, val movies: List<MovieRecord>,
                           val neighbors: Map<Int, List<Neighbor>>, val facts: Map<Int, FactRow>,
                           val votes: Map<Int, List<Int>>, private val similar: Map<Int, IntArray>) {

    /** Content edges between films of [known] (app IDs), in stored order, without self-loops. */
    fun similar(known: Set<Int>): Map<Int, List<Neighbor>> {
        val out = HashMap<Int, List<Neighbor>>(similar.size * 2)
        for ((raw, packed) in similar) {
            val source = IMPORT_OFFSET + raw
            if (source !in known) continue
            val row = ArrayList<Neighbor>(packed.size / 2)
            for (i in packed.indices step 2) {
                val target = IMPORT_OFFSET + packed[i]
                if (target in known && target != source) row += Neighbor(source, row.size, target, packed[i + 1] / 100000.0)
            }
            out[source] = row
        }
        return out
    }

    companion object {
        private val roles = Role.entries.toTypedArray()

        fun read(input: InputStream): FilmContent {
            val buffer = ByteBuffer.wrap(input.readExactly())
            val magic = ByteArray(4).also { buffer.get(it) }
            require(String(magic, Charsets.US_ASCII) == "KFC1") { "Неизвестный формат данных о фильмах" }
            fun text(): String {
                val size = buffer.short.toInt() and 0xFFFF
                val s = String(buffer.array(), buffer.position(), size, Charsets.UTF_8)
                buffer.position(buffer.position() + size)
                return s
            }
            fun varint(): Int {
                var value = 0
                var shift = 0
                while (true) {
                    val b = buffer.get().toInt() and 0xFF
                    value = value or ((b and 0x7F) shl shift)
                    if (b < 0x80) return value
                    shift += 7
                }
            }
            fun u8() = buffer.get().toInt() and 0xFF
            val version = text()
            val similarVersion = text()
            val movies = List(buffer.int) {
                MovieRecord(IMPORT_OFFSET + buffer.int, text(), buffer.short.toInt(), text(), buffer.double)
            }
            val coRated = buffer.int
            val neighbors = HashMap<Int, List<Neighbor>>(coRated * 2)
            repeat(coRated) {
                val source = IMPORT_OFFSET + buffer.int
                neighbors[source] = List(u8()) { position -> Neighbor(source, position, IMPORT_OFFSET + buffer.int, buffer.double) }
            }
            val strings = Array(buffer.int) { text() }
            val films = buffer.int
            val facts = HashMap<Int, FactRow>(films * 2)
            val votes = HashMap<Int, List<Int>>(films * 2)
            repeat(films) {
                val id = buffer.int
                val title = varint().let { if (it == 0) "" else strings[it - 1] }
                val minutes = (buffer.short.toInt() and 0xFFFF).takeIf { it > 0 }
                val countries = List(u8()) { strings[varint()] }
                val people = List(u8()) { Credit(strings[varint()], strings[varint()], roles[u8()]) }
                val topics = List(u8()) { strings[varint()] }
                val grades = List(u8()) { varint() }
                if (title.isNotEmpty() || countries.isNotEmpty() || minutes != null || people.isNotEmpty() || topics.isNotEmpty())
                    facts[id] = FactRow(title, countries, minutes, people, topics)
                if (grades.isNotEmpty()) votes[id] = grades
            }
            val rows = buffer.int
            val similar = HashMap<Int, IntArray>(rows * 2)
            repeat(rows) {
                val source = buffer.int
                similar[source] = IntArray(u8() * 2) { buffer.int }
            }
            require(!buffer.hasRemaining()) { "Данные о фильмах повреждены" }
            return FilmContent(version, similarVersion, movies, neighbors, facts, votes, similar)
        }
    }
}
