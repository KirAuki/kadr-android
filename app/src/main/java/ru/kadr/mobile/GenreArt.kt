package ru.kadr.mobile

import androidx.compose.ui.graphics.Color

/**
 * MovieLens genres with their Russian label and the tone of a typographic cover. Declaration order is the priority of
 * the main genre: the most specific kind of film wins, so «Pulp Fiction» (Comedy · Crime · Drama · Thriller) is crime,
 * not comedy. Every tone is dark enough for TextMain at ≥ 7:1 (GenreArtTest).
 */
internal enum class Genre(val key: String, val label: String, val tone: Color) {
    Animation("Animation", "Анимация", Color(0xFF6A2F55)),
    Documentary("Documentary", "Документальный", Color(0xFF3D4A3A)),
    Horror("Horror", "Ужасы", Color(0xFF4D1F24)),
    ScienceFiction("Sci-Fi", "Фантастика", Color(0xFF23485A)),
    Fantasy("Fantasy", "Фэнтези", Color(0xFF344F3A)),
    Western("Western", "Вестерн", Color(0xFF6A4426)),
    War("War", "Военный", Color(0xFF49452F)),
    Musical("Musical", "Мюзикл", Color(0xFF5C2F4F)),
    Noir("Film-Noir", "Нуар", Color(0xFF3A3636)),
    Crime("Crime", "Криминал", Color(0xFF4A2A2A)),
    Mystery("Mystery", "Детектив", Color(0xFF2E3D57)),
    Thriller("Thriller", "Триллер", Color(0xFF3F2C4F)),
    Romance("Romance", "Мелодрама", Color(0xFF6A3442)),
    Comedy("Comedy", "Комедия", Color(0xFF57501C)),
    Adventure("Adventure", "Приключения", Color(0xFF5E4A22)),
    Action("Action", "Боевик", Color(0xFF6B2E25)),
    Children("Children's", "Детский", Color(0xFF2A5045)),
    Drama("Drama", "Драма", Color(0xFF553A33));

    companion object {
        /** ML-32M renamed «Children's» to «Children». */
        val byKey = entries.associateBy { it.key } + ("Children" to Children)
    }
}

internal fun genreLabel(key: String) = Genre.byKey[key]?.label ?: if (key == "IMAX") "IMAX" else key

/** The film's main genre by [Genre] priority, the same on every screen; null when it has no known genre. */
internal fun Film.mainGenre(): Genre? = genre.split(" · ").mapNotNull(Genre.byKey::get).minOrNull()

internal fun Film.metadata(compact: Boolean = false): String {
    val labels = if (compact) listOf(mainGenre()?.label ?: genreLabel(genre.substringBefore(" · ")))
                 else genre.split(" · ").map(::genreLabel)
    return (listOfNotNull(year.takeIf { it > 0 }?.toString()) + labels).filter { it.isNotBlank() }.joinToString(" · ")
}
