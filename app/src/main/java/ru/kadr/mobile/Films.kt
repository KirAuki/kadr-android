package ru.kadr.mobile

import androidx.annotation.DrawableRes

data class Film(val id: Int, val title: String, val year: Int, val genre: String, @DrawableRes val cover: Int,
                val summary: String, val catalogTitle: String = "", val facts: FilmFacts = FilmFacts()) {
    val searchableTitle = listOf(title, catalogTitle, displayCatalogTitle(catalogTitle)).joinToString("\n").lowercase().replace('ё', 'е')
}

data class FilmFacts(val directors: List<String> = emptyList(), val countries: List<String> = emptyList(),
                     val minutes: Int? = null, val votes: List<Int> = emptyList()) {
    val voteCount = votes.sum()
    val average = if (voteCount > 0) votes.withIndex().sumOf { (index, count) -> (index + 1) * count }.toDouble() / voteCount else null
}

val films = listOf(
    Film(1, "За пределами света", 2024, "Фантастика", R.drawable.poster_1, "На краю вечной ночи астроном ловит сигнал с маяка, который давно погас. Чтобы узнать отправителя, ей предстоит пересечь границу света."),
    Film(2, "Тихий город", 2023, "Драма", R.drawable.poster_2, "Вернувшись домой, звукорежиссёр собирает голоса исчезающего квартала и узнаёт в одной из записей историю своей семьи."),
    Film(3, "Глубина", 2022, "Триллер", R.drawable.poster_3, "Закрытая подводная станция выходит на связь после долгого молчания. У дежурного водолаза есть одна смена, чтобы понять её сообщение."),
    Film(4, "Письма к лету", 2021, "Драма", R.drawable.poster_4, "В старом почтовом ящике школьная учительница находит стопку писем. Она решает доставить их адресатам до конца каникул."),
    Film(5, "Последний маршрут", 2024, "Приключения", R.drawable.poster_5, "Последний рейс горного автобуса превращается в незапланированную экспедицию, когда на дороге исчезает единственный указатель."),
    Film(6, "Почти понедельник", 2023, "Комедия", R.drawable.poster_6, "Два соседа решают обменяться планами на воскресенье. К вечеру каждый оказывается на семейном празднике другого."),
    Film(7, "Орбита памяти", 2020, "Фантастика", R.drawable.poster_7, "Архивист на орбитальной станции получает собственные воспоминания с завтрашней датой."),
    Film(8, "После полуночи", 2022, "Триллер", R.drawable.poster_8, "Ведущая ночного эфира узнаёт один и тот же голос у нескольких незнакомых слушателей.")
)
