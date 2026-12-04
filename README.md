# Кадр

Учебное Android-приложение для персонального выбора фильмов. Акулов Кирилл, группа 264-332. Kotlin, Jetpack Compose и Room. [Состояние и задачи](PROJECT_PLAN.md).

## Запуск

В Android Studio откройте папку `kadr-android`, дождитесь Gradle Sync, выберите устройство и запустите `app`. Требуются JDK 17, Android SDK Platform 35 и Android 8 или новее. Текущая версия приложения 0.4.

```powershell
.\gradlew.bat :app:assembleDebug
```

Сборка находится в `app/build/outputs/apk/debug/app-debug.apk`. При первом открытии приложение заполняет локальную базу и сразу показывает главную с фильмами MovieLens. Для повторного запуска используются данные на устройстве. После обновления старые оценки и закладки доступны в общей коллекции, включая прежние восемь авторских фильмов.

При первой сборке из чистого Git-репозитория Gradle загружает официальный архив MovieLens 1M (около 6 МБ), проверяет SHA-256 и вызывает Node.js 18+ для подготовки каталога и распределений оценок. Если в `research/local` уже есть `ml-1m.kadr.json` и `ml-1m.stats.json`, сборка использует их без подготовки. В общей учебной папке эти файлы уже подготовлены. На телефоне сеть, Node.js и выбор файлов для запуска не нужны.

## Показ за три минуты

1. Откройте главную и карточку «Побег из Шоушенка». Посмотрите сюжет, сведения о фильме, оценки зрителей и похожие фильмы.
2. В каталоге найдите «Историю игрушек» по-русски или по запросу `Toy Story`. В карточке нажмите «Посмотреть позже», поставьте пять звёзд и откройте «Историю игрушек 2» из похожих. Системная кнопка «Назад» возвращает к предыдущей карточке.
3. Откройте коллекцию, затем главную. В подборке доступно объяснение с переходом к фильму из истории. Открыть список определённого жанра можно из карточки или из тематических полок на главной.
4. В настройках можно изменить режим и персонализацию. В debug-сборке доступен стенд с пятью измерениями и экспортом CSV. Обновление каталога из файла здесь служит для исследовательских экспериментов.

## Содержание и источники

- В учебном APK встроены 3883 фильма, индекс сходства и гистограммы зрительских оценок, рассчитанные на обучающей части. Сырьё, индивидуальные истории и промежуточный пакет хранятся в игнорируемой папке `research/local`. Набор предоставлен GroupLens для исследований. Для публичного распространения сборки с данными условия набора требуют отдельного разрешения. [MovieLens 1M и условия](https://grouplens.org/datasets/movielens/1m/). [Метод и результаты](research/README.md).
- Снимок Wikidata сопоставлен по точному ID MovieLens. Для 3799 фильмов найдены сведения, в том числе 3057 русских названий, 3694 карточки с режиссёром и 3323 с однозначным хронометражем в минутах. Когда источник указывает несколько вариантов продолжительности, приложение опускает поле. Снимок хранится в `app/src/main/assets/film-facts.json`. Обновление запускается отдельно командой `python research/enrich_catalog.py`. [Свойство MovieLens](https://www.wikidata.org/wiki/Property:P14449). [Условия Wikidata](https://www.wikidata.org/wiki/Wikidata:Licensing).
- Для редакционной подборки написаны краткие русские описания без развязки. Сведения о съёмочной группе и статистика выводятся только для совпадающего издания каталога. Гистограмма показывает, сколько зрителей поставили каждый балл от 1 до 5. Для навигации по фильмам используются соседи обученного индекса, при их отсутствии предлагаются фильмы того же жанра.

## Проверки

```powershell
python research/evaluate.py --split validation
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat -PkadrIsolatedTest :app:connectedDebugAndroidTest
```

Тесты на устройстве работают с отдельным приложением `.qa`. Проверяются прямой вход в MovieLens, сохранение прежней коллекции, поиск, рейтинг, фильтры, переходы по похожим фильмам, повторное открытие, поворот, крупный шрифт, обновление пакета и ошибка импорта.

## Обложки

Для девяти фильмов подготовлены индивидуальные иллюстрации `feature_*.jpg`, для других фильмов MovieLens встроены 18 жанровых изображений `art_*.jpg`. Авторские фильмы прежней коллекции используют `poster_*.webp` в [ресурсах приложения](app/src/main/res/drawable-nodpi). Для анимации используется соответствующий рисунок, для остальных многожанровых фильмов выбор среди их жанров стабилен по ID. Изображения для жанров созданы встроенным ImageGen двумя сетками 3 × 3. Из каждой ячейки сохранён отдельный JPEG с качеством 86.

<details>
<summary>Промпты для двух листов иллюстраций</summary>

**Лист 1**

Use case: editorial illustration, original cinematic genre artwork for an offline Android film catalog. Asset: a single EXACT GRID contact sheet texture atlas with 3 equal columns and 3 equal rows, square overall, 9 square edge-to-edge cells. No gaps, no margins, no outlines, no type or numbers of any kind. Precisely at one third and two thirds each dimension, transition sharply to the next independent unmixed scene. All 9 cells are separate stunning duotone risograph / screenprinted film festival illustrations on toothy paper, cinematic silhouettes and tactile halftone shadows, exquisite composition, strong foreground subject in middle of each cell both horizontally and vertically safe for thumbnail crops. Each tile has a unique mood. Top left: sci-fi, oversized coral sun behind a solitary dark astronaut and layered jagged violet mountain. Top middle: moody noir, empty cyan rainy alley reflecting a single amber-lit doorway. Top right: comedy, pink-orange sunlit mustard tabletop with a single banana peel and a tipped turquoise bowler hat. Middle left: romance/drama, deep blue night train compartment window, two silhouettes and a brilliant amber passing landscape. Middle center: action, vivid vermilion vintage rally car twisting on an alpine hairpin, pine shadows. Middle right: fantasy & animation, mint green illuminated forest and tiny cream paper bird in flight, layered indigo paper shapes. Bottom left: adventure/western, acid-gold desert mesa, petrol-blue shadows, distant mountain pass and lone traveler. Bottom middle: classic drama & documentary, cool lavender city rooftops filled by one huge warm-lit apartment window with a quiet silhouette. Bottom right: musical, ruby stage curtain framing golden spotlight on a black grand piano. Make each a complete considered original cinematic cover in the same graphic series; no identifiable existing films, celebrities, art titles, letters, text, brands, signatures or poster credits. Sharp layout with nine uniform square regions in exactly this order.

**Лист 2**

Create a SINGLE SQUARE texture atlas for a cinematic editorial genre-illustration library. Precisely 3 columns × 3 rows. 9 EQUAL square cells, exactly touching with boundaries at 1/3 and 2/3 in both axes; NO GAPS, FRAMES, TEXT, characters in writing, numbers, signature, logos, or credits. Each cell is a complete original film festival key art illustration, not tied to existing film. Beautiful dramatic stylized physical screenprints with paper grain, tactile risograph ink, geometric cut-paper shadows, a few rich vibrant hues against black and navy, sharp central silhouette legible even as small thumbnails and in central horizontal crop. In exact order top to bottom, left to right: 1) Animation: charming bright orange stylized fox leaping across a huge pale moon with deep teal pines. 2) Children's stories: a handmade bright red paper sailboat on an oversized cobalt water puddle in warm rainy sunlight. 3) Crime: a mysterious gloved hand and half open vintage vault under green desk lamp, chiaroscuro and amber glints. 4) Documentary: a saffron raking sun through an old photographic camera bellows on an ochre field overlooking a small town. 5) Horror: red light spills through a partly-open attic door, crooked inky blue branches casting eerie shadows, no gore. 6) Mystery: angular magnifying glass concentrates a yellow spot on a deep purple maze of old hotel corridors. 7) Thriller: a huge emerald eye glimpsed in a diagonal cold shard of mirror against dark indigo with turquoise highlights. 8) War: a single worn empty helmet resting in a dusky ochre field with a huge pale stark sky and disused telephone poles, no fighting. 9) Western: Indian-red desert buttes, cobalt sky, foreground black lone cowboy hat silhouette, bright sun. Nine distinct and independent compositions, same fine art direction, quiet clear anatomy and no visual noise. Crisp square grid, zero margins and no strokes separating cells. Final asset is the atlas itself, edge-to-edge images only.

**Лист 3, индивидуальные иллюстрации**

A square 3 by 3 texture atlas for a film library interface. Create nine original, calm, editorial still-life illustrations without people or lettering. Precisely nine equally sized square panels, touching edge to edge, each composed independently. Tactile printmaking on paper, rich midnight-blue shadows, colored light, strong central objects, refined cinematic book-cover design. Top row: (1) a folded paper boat on a rain-dappled blue windowsill with warm dawn light beyond; (2) a small handmade wooden toy rocket and a felt toy hat lying on a mustard yellow bedroom floor; (3) a vintage wooden game board and two red dice lit through exuberant emerald houseplant leaves. Middle row: (4) a single red carnation on a dark walnut desk crossed by amber evening light; (5) seven simple woven straw hats resting in rows by a gold rice field in light rain; (6) two small round dark-green lenses on a glossy emerald tile with repeating reflections. Bottom row: (7) an old clock tower reflected on wet indigo cobblestones at twilight with two sweeping red light trails; (8) a polished honey-colored amber stone with a tiny fossil insect and botanical fern fronds; (9) adjacent brick apartment windows seen from a quiet courtyard at dusk, one golden room glowing between red curtains. Print each like a distinct screenprinted artwork for a curated collection. No reproductions, text, brands, signatures, flags, known characters, borders or margins.

</details>
