# Кадр

Учебное Android-приложение для персонального выбора фильмов. Акулов Кирилл, группа 264-332. Платформа: Kotlin, Jetpack Compose, Room. [Состояние и дальнейшая работа](PROJECT_PLAN.md).

## Запуск

В Android Studio откройте эту папку, дождитесь синхронизации, выберите устройство и запустите модуль `app`. Gradle Wrapper 8.14.5, JDK 17, Android SDK Platform 35, Build Tools 34.0.0. Для запуска нужен Android 8 (API 26) или новее.

```powershell
.\gradlew.bat :app:assembleDebug
```

APK находится в `app/build/outputs/apk/debug/app-debug.apk`. При обновлении ставьте сборку поверх предыдущей с той же подписью. Приложение переносит прежние оценки, закладки и настройку жанров при первом создании базы Room.

## Показ за три минуты

1. На чистой установке нажмите «Подобрать фильмы», оцените «Глубину» на пять и завершите знакомство. Другой путь с первого экрана ведёт сразу в каталог.
2. На главной откройте «Почему этот фильм?» у триллера «После полуночи». Из объяснения перейдите к «Глубине». В карточке добавьте фильм в «Посмотреть».
3. В каталоге откройте фильтры, выберите триллеры и 2022 год. Проверьте скрытие оценённых, отмену черновика и сброс. В коллекции закладки и оценки доступны на отдельных вкладках.
4. Перезапустите приложение. История сохраняется. В настройках можно изменить режим, выключить персонализацию, переключить каталог или подтвердить сброс личных данных.
5. В debug-сборке откройте «Стенд исследования» и запустите измерение. Экран результатов показывает медиану пяти запусков и счётчики работы. Кнопка экспорта сохраняет CSV через системный диалог Android.

## Данные

В APK входят восемь вымышленных фильмов с авторскими обложками. Для исследования на устройстве загрузите подготовленный `ml-1m.kadr.json` через «Настройки → Импортировать каталог». Исходные рейтинги и сгенерированный пакет хранятся локально вне Git. После импорта 18 жанровых иллюстраций доступны без сети. Полное название и все жанры видны в карточке. На узком экране при крупном шрифте каталог переключается в список. У авторского каталога и MovieLens отдельные идентификаторы. Смена каталога сохраняет обе коллекции. Инструкция и ограничения измерений приведены в [research/README.md](research/README.md).

## Проверки

`testDebugUnitTest` проверяет логику подбора. При наличии подготовленных пакета и эталонной выдачи также проверяются 144 сочетания истории, бюджета и метода на MovieLens. Для версии 0.3 пересоздайте эталоны командой `python research/evaluate.py --split validation`. Для тестов на эмуляторе используйте отдельное приложение с суффиксом `.qa`:

```powershell
.\gradlew.bat -PkadrIsolatedTest :app:connectedDebugAndroidTest
```

Тесты проходят сценарии первого входа, оценки, объяснения и фильтрации, и проверяют миграцию, импорт и доступность длинного названия и формы оценки при шрифте 200%. При отсутствии полного локального пакета в QA для проверки импорта используется небольшой тестовый пример. Тестовые операции с данными выполняются в изолированном приложении.

## Обложки

Для восьми авторских фильмов используются индивидуальные `poster_*.webp`. Для материалов MovieLens встроены 18 жанровых изображений `art_*.jpg` в [ресурсах приложения](app/src/main/res/drawable-nodpi). В карточке такого фильма есть подпись «Жанровая иллюстрация». Для анимации используется соответствующий рисунок, для остальных многожанровых фильмов выбор среди их жанров стабилен по ID. Изображения для жанров созданы встроенным ImageGen двумя сетками 3 × 3. Из каждой ячейки сохранён отдельный JPEG с качеством 86.

<details>
<summary>Промпты для двух листов иллюстраций</summary>

**Лист 1**

Use case: editorial illustration, original cinematic genre artwork for an offline Android film catalog. Asset: a single EXACT GRID contact sheet texture atlas with 3 equal columns and 3 equal rows, square overall, 9 square edge-to-edge cells. No gaps, no margins, no outlines, no type or numbers of any kind. Precisely at one third and two thirds each dimension, transition sharply to the next independent unmixed scene. All 9 cells are separate stunning duotone risograph / screenprinted film festival illustrations on toothy paper, cinematic silhouettes and tactile halftone shadows, exquisite composition, strong foreground subject in middle of each cell both horizontally and vertically safe for thumbnail crops. Each tile has a unique mood. Top left: sci-fi, oversized coral sun behind a solitary dark astronaut and layered jagged violet mountain. Top middle: moody noir, empty cyan rainy alley reflecting a single amber-lit doorway. Top right: comedy, pink-orange sunlit mustard tabletop with a single banana peel and a tipped turquoise bowler hat. Middle left: romance/drama, deep blue night train compartment window, two silhouettes and a brilliant amber passing landscape. Middle center: action, vivid vermilion vintage rally car twisting on an alpine hairpin, pine shadows. Middle right: fantasy & animation, mint green illuminated forest and tiny cream paper bird in flight, layered indigo paper shapes. Bottom left: adventure/western, acid-gold desert mesa, petrol-blue shadows, distant mountain pass and lone traveler. Bottom middle: classic drama & documentary, cool lavender city rooftops filled by one huge warm-lit apartment window with a quiet silhouette. Bottom right: musical, ruby stage curtain framing golden spotlight on a black grand piano. Make each a complete considered original cinematic cover in the same graphic series; no identifiable existing films, celebrities, art titles, letters, text, brands, signatures or poster credits. Sharp layout with nine uniform square regions in exactly this order.

**Лист 2**

Create a SINGLE SQUARE texture atlas for a cinematic editorial genre-illustration library. Precisely 3 columns × 3 rows. 9 EQUAL square cells, exactly touching with boundaries at 1/3 and 2/3 in both axes; NO GAPS, FRAMES, TEXT, characters in writing, numbers, signature, logos, or credits. Each cell is a complete original film festival key art illustration, not tied to existing film. Beautiful dramatic stylized physical screenprints with paper grain, tactile risograph ink, geometric cut-paper shadows, a few rich vibrant hues against black and navy, sharp central silhouette legible even as small thumbnails and in central horizontal crop. In exact order top to bottom, left to right: 1) Animation: charming bright orange stylized fox leaping across a huge pale moon with deep teal pines. 2) Children's stories: a handmade bright red paper sailboat on an oversized cobalt water puddle in warm rainy sunlight. 3) Crime: a mysterious gloved hand and half open vintage vault under green desk lamp, chiaroscuro and amber glints. 4) Documentary: a saffron raking sun through an old photographic camera bellows on an ochre field overlooking a small town. 5) Horror: red light spills through a partly-open attic door, crooked inky blue branches casting eerie shadows, no gore. 6) Mystery: angular magnifying glass concentrates a yellow spot on a deep purple maze of old hotel corridors. 7) Thriller: a huge emerald eye glimpsed in a diagonal cold shard of mirror against dark indigo with turquoise highlights. 8) War: a single worn empty helmet resting in a dusky ochre field with a huge pale stark sky and disused telephone poles, no fighting. 9) Western: Indian-red desert buttes, cobalt sky, foreground black lone cowboy hat silhouette, bright sun. Nine distinct and independent compositions, same fine art direction, quiet clear anatomy and no visual noise. Crisp square grid, zero margins and no strokes separating cells. Final asset is the atlas itself, edge-to-edge images only.

</details>
