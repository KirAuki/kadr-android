package ru.kadr.mobile

import org.json.JSONArray
import org.json.JSONTokener
import java.io.InputStream

// JSON readers of the content sources. The app reads them packed (FilmContent); tests use these as the reference.

/**
 * Calls [entry] for each key of the JSON object the tokener stands before; [entry] must consume the value (nextValue()
 * or a nested forEachEntry). Only one value is materialised at a time: a whole-document JSONObject of the 32M content
 * assets took tens of megabytes at start-up and ran the 192 MB app heap out of memory.
 */
internal fun JSONTokener.forEachEntry(entry: JSONTokener.(String) -> Unit) {
    if (nextClean() != '{') throw syntaxError("Expected {")
    if (nextClean() == '}') return
    back()
    while (true) {
        val key = nextValue() as? String ?: throw syntaxError("Expected a key")
        if (nextClean() != ':') throw syntaxError("Expected :")
        entry(key)
        when (nextClean()) {
            ',' -> continue
            '}' -> return
            else -> throw syntaxError("Expected , or }")
        }
    }
}

internal fun InputStream.tokener() = JSONTokener(String(readBytes(), Charsets.UTF_8))


/** `film-similar.json` edges between films of [known], as FilmContent.similar gives them. */
internal fun parseSimilar(input: InputStream, known: Set<Int>): Map<Int, List<Neighbor>> {
    val out = HashMap<Int, List<Neighbor>>()
    input.tokener().forEachEntry { key ->
        if (key != "edges") { nextValue(); return@forEachEntry }
        forEachEntry { id ->
            val row = nextValue() as JSONArray
            val source = IMPORT_OFFSET + id.toInt()
            if (source !in known) return@forEachEntry
            out[source] = (0 until row.length()).mapNotNull { i ->
                val pair = row.getJSONArray(i)
                val target = IMPORT_OFFSET + pair.getInt(0)
                if (target in known && target != source) target to pair.getDouble(1) else null
            }.mapIndexed { position, (target, similarity) -> Neighbor(source, position, target, similarity) }
        }
    }
    return out
}
