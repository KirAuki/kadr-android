package ru.kadr.mobile

import androidx.annotation.DrawableRes

private enum class GenreArt(val key: String, val label: String, @DrawableRes val image: Int) {
    Action("Action", "Боевик", R.drawable.art_action),
    Adventure("Adventure", "Приключения", R.drawable.art_adventure),
    Animation("Animation", "Анимация", R.drawable.art_animation),
    Children("Children's", "Детский", R.drawable.art_children),
    Comedy("Comedy", "Комедия", R.drawable.art_comedy),
    Crime("Crime", "Криминал", R.drawable.art_crime),
    Documentary("Documentary", "Документальный", R.drawable.art_documentary),
    Drama("Drama", "Драма", R.drawable.art_drama),
    Fantasy("Fantasy", "Фэнтези", R.drawable.art_fantasy),
    Noir("Film-Noir", "Нуар", R.drawable.art_noir),
    Horror("Horror", "Ужасы", R.drawable.art_horror),
    Musical("Musical", "Мюзикл", R.drawable.art_musical),
    Mystery("Mystery", "Детектив", R.drawable.art_mystery),
    Romance("Romance", "Мелодрама", R.drawable.art_romance),
    ScienceFiction("Sci-Fi", "Фантастика", R.drawable.art_scifi),
    Thriller("Thriller", "Триллер", R.drawable.art_thriller),
    War("War", "Военный", R.drawable.art_war),
    Western("Western", "Вестерн", R.drawable.art_western);

    companion object {
        /** ML-32M renamed «Children's» to «Children». */
        val byKey = entries.associateBy { it.key } + ("Children" to Children)
    }
}

internal fun genreLabel(key: String) = GenreArt.byKey[key]?.label ?: if (key == "IMAX") "IMAX" else key

@DrawableRes
internal fun posterResource(film: Film): Int {
    if (film.cover != 0) return film.cover
    return film.artGenre()?.image ?: R.drawable.art_documentary
}

private fun Film.artGenre(): GenreArt? {
    val available = genre.split(" · ").mapNotNull(GenreArt.byKey::get)
    if (available.isEmpty()) return null
    if (GenreArt.Animation in available) return GenreArt.Animation
    // Keep the art consistent between the list, collection and detail for a multi-genre film.
    return available[Math.floorMod(id, available.size)]
}

internal fun Film.metadata(compact: Boolean = false): String {
    val labels = if (compact) listOf(artGenre()?.label ?: genreLabel(genre.substringBefore(" · ")))
                 else genre.split(" · ").map(::genreLabel)
    return (listOfNotNull(year.takeIf { it > 0 }?.toString()) + labels).filter { it.isNotBlank() }.joinToString(" · ")
}
