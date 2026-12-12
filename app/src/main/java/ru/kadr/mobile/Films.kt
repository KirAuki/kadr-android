package ru.kadr.mobile

data class Film(val id: Int, val title: String, val year: Int, val genre: String,
                val summary: String, val catalogTitle: String = "", val facts: FilmFacts = FilmFacts()) {
    /**
     * Search text, built on first use instead of for the whole catalogue at start: LibraryModel.prepareSearch builds it
     * in the background when the catalogue opens (research/experiments/2026-12-12-startup-memory.md).
     */
    val searchableTitle by lazy(LazyThreadSafetyMode.PUBLICATION) {
        listOf(title, catalogTitle, displayCatalogTitle(catalogTitle)).joinToString("\n").normalizedSearch()
    }
    /** Names of directors, writers and cast, so a search for a person finds their films; built like [searchableTitle]. */
    val searchablePeople by lazy(LazyThreadSafetyMode.PUBLICATION) {
        facts.people.joinToString("\n") { it.name }.normalizedSearch()
    }
}

internal fun String.normalizedSearch() = lowercase().replace('ё', 'е')

enum class Role(val label: String) { Director("Режиссёр"), Writer("Сценарист"), Actor("Актёр") }

/** A person credited on a film. [id] is the Wikidata QID, stable across catalogue updates. */
data class Credit(val id: String, val name: String, val role: Role) {
    val roleLabel get() = role.label
}

/**
 * [people] lists directors, writers and cast in credit order; [topics] are Wikidata subjects of the film.
 * [votes] counts training ratings from the lowest grade up: 5 whole stars (ML-1M) or 10 half stars 0.5…5 (ML-32M).
 */
data class FilmFacts(val countries: List<String> = emptyList(), val minutes: Int? = null, val votes: List<Int> = emptyList(),
                     val people: List<Credit> = emptyList(), val topics: List<String> = emptyList()) {
    val directors get() = people.filter { it.role == Role.Director }
    val writers get() = people.filter { it.role == Role.Writer }
    val cast get() = people.filter { it.role == Role.Actor }
    val voteCount = votes.sum()
    /** Value of the grade at [index] of [votes], in stars. */
    fun grade(index: Int): Double = (index + 1) * 5.0 / votes.size
    val average = if (voteCount > 0) votes.indices.sumOf { grade(it) * votes[it] } / voteCount else null
}

/** Demo films of 0.1–0.5: LibraryModel migrates their old SharedPreferences ratings. No artwork: they get typographic covers. */
val films = listOf(
    Film(1, "За пределами света", 2024, "Фантастика", "На краю вечной ночи астроном ловит сигнал с маяка, который давно погас. Чтобы узнать отправителя, ей предстоит пересечь границу света."),
    Film(2, "Тихий город", 2023, "Драма", "Вернувшись домой, звукорежиссёр собирает голоса исчезающего квартала и узнаёт в одной из записей историю своей семьи."),
    Film(3, "Глубина", 2022, "Триллер", "Закрытая подводная станция выходит на связь после долгого молчания. У дежурного водолаза есть одна смена, чтобы понять её сообщение."),
    Film(4, "Письма к лету", 2021, "Драма", "В старом почтовом ящике школьная учительница находит стопку писем. Она решает доставить их адресатам до конца каникул."),
    Film(5, "Последний маршрут", 2024, "Приключения", "Последний рейс горного автобуса превращается в незапланированную экспедицию, когда на дороге исчезает единственный указатель."),
    Film(6, "Почти понедельник", 2023, "Комедия", "Два соседа решают обменяться планами на воскресенье. К вечеру каждый оказывается на семейном празднике другого."),
    Film(7, "Орбита памяти", 2020, "Фантастика", "Архивист на орбитальной станции получает собственные воспоминания с завтрашней датой."),
    Film(8, "После полуночи", 2022, "Триллер", "Ведущая ночного эфира узнаёт один и тот же голос у нескольких незнакомых слушателей.")
)
