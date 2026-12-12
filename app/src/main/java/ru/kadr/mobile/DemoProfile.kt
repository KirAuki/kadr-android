package ru.kadr.mobile

/**
 * A filled profile for trying the app and for screenshots (debug builds: Настройки → «Заполнить демо-профилем»; the
 * audit harness uses the same data). MovieLens IDs without [IMPORT_OFFSET]. A varied taste: classics, animation,
 * science fiction, crime; a few low and half-star scores.
 */
internal object DemoProfile {
    val ratings: Map<Int, Double> = linkedMapOf(
        1 to 5.0, 2571 to 4.5, 318 to 5.0, 858 to 4.0, 1270 to 4.5, 480 to 3.5, 356 to 4.0, 2019 to 5.0, 904 to 4.5,
        260 to 4.0, 296 to 4.5, 50 to 4.0, 3114 to 4.5, 589 to 3.5, 1097 to 3.0, 2 to 2.5, 1196 to 4.0, 1198 to 4.0,
        541 to 4.5, 1580 to 2.0, 527 to 4.5, 593 to 4.0, 47 to 4.0, 2959 to 3.5, 4993 to 4.0, 79132 to 4.5,
        58559 to 4.0, 1210 to 3.5, 1136 to 5.0, 2700 to 1.5)

    /** «Амели», «Жизнь прекрасна», «Умница Уилл Хантинг», «Зелёная миля». */
    val saved = listOf(4973, 2324, 1704, 3147)

    /** The favourite people are the directors of these films: Tarantino, Nolan, Fincher. */
    val favoriteDirectorsOf = listOf(296, 79132, 2959)
}
