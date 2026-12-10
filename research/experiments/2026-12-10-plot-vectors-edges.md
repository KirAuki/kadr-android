# Опыт: векторы сюжетов rubert-tiny2 в контентных рёбрах

- **Дата:** 10 декабря 2026 года
- **Код:** коммиты `c655a51`, `fc4cdc1`
- **Вопрос:** станут ли контентные рёбра («Сюжет и люди») точнее, если сходство сюжетов считать нейросетевыми векторами вместо TF-IDF по английской статье?

## Условия

- **Модель:** [cointegrated/rubert-tiny2](https://huggingface.co/cointegrated/rubert-tiny2) (MIT): 3 слоя, 312 измерений, вектор CLS, нормирован.
- **Тексты:** поставляемые сюжеты `app/src/main/assets/film-plots` — 10 888 фильмов на русском, из них 1 579 в машинном переводе. Обрезка до 512 токенов.
- **Время кодирования:** 68 с на 6 потоках CPU; стенд — 25 736 сюжетов за 167 с.
- **Центрирование:** векторы центрированы (вычтен средний вектор), иначе косинус любой пары около 0,5. Для каждого фильма берутся 50 ближайших с косинусом > 0.
- **Каналы рёбер** (`build_content.py`):
  - было: TF-IDF 0,5, люди 0,3, темы 0,2;
  - новый канал `plot` с весом из `--channels`.
- **Оценка:** evaluate32, каталог ≥100, 5000 пользователей validation, 10 000 сценариев.

```powershell
<venv>\Scripts\python.exe research/embed_plots.py
$N = "research/local/vectors/app/plot-neighbors.json"; $O = "research/local/vectors/app"
py -3 research/build_content.py --plot-neighbors $N --channels text=0.5,plot=0.5,people=0.3,meta=0.2 --similar-only $O/similar-add.json
py -3 research/build_content.py --plot-neighbors $N --channels plot=0.5,people=0.3,meta=0.2 --similar-only $O/similar-replace.json
py -3 research/build_content.py --plot-neighbors $N --channels text=0.5,plot=0.25,people=0.3,meta=0.2 --similar-only $O/similar-half.json
foreach ($v in "add","replace","half") { py -3 research/evaluate32.py --users 5000 --workers 5 --catalogs 100 --modes adaptive,content,shelf-hybrid@full --similar $O/similar-$v.json --tag=-plot-$v-app }
py -3 research/evaluate32.py --users 5000 --workers 5 --catalogs 100 --modes adaptive,content,shelf-hybrid@full --tag=-plot-base-app
```

Контроль: без новых опций `build_content.py --similar-only` выдаёт файл, побайтово совпадающий с ассетом.

## Результаты

**Распределение косинусов** (медиана по фильмам): 1-й сосед 0,506, 5-й — 0,446, 20-й — 0,393, 50-й — 0,355.

**Примеры соседей:**
- «Звёздные войны. Эпизод IV» → другие эпизоды «Звёздных войн»;
- «История игрушек» → «История игрушек: Большой побег», «История игрушек 2», «4»;
- «Криминальное чтиво» → «Спасти мистера Бэнкса», «Человек на все времена», «7 дней в аду» — шум.

| Каналы | «Сюжет и люди»: NDCG@10 | PSR@10 | Recall середины | Полка: recall середины | Автоматический: NDCG@10 |
|---|---:|---:|---:|---:|---:|
| TF-IDF 0,5, люди 0,3, темы 0,2 (как в 0.7) | 0,0327 | 0,0192 | 0,0129 | 0,0579 | 0,0997 |
| + векторы 0,5 | 0,0285 | 0,0160 | 0,0093 | 0,0578 | 0,0994 |
| векторы 0,5 вместо TF-IDF | 0,0264 | 0,0148 | 0,0098 | 0,0574 | 0,0995 |
| + векторы 0,25 | 0,0328 | 0,0186 | 0,0122 | 0,0581 | 0,0997 |

## Выводы

1. Векторы rubert-tiny2 контентный канал не улучшают; при весе 0,5 он ухудшается на 13–19 % по NDCG.
2. Вероятная причина — ровный ряд косинусов, который размывает точные совпадения по людям и темам.
3. Рёбра приложения не менялись.
4. Можно проверить отдельно: учитель, обученный на поиск (multilingual-e5), или векторы только как фильтр поверх TF-IDF.

## Выгрузки

- Итоги: `data/2026-12-10-plot-vectors-edges/validation-summary-plot-{base,add,replace,half}-app.json`.
- Векторы и соседи (не в git): `research/local/vectors/app/plot-vectors.npz`, `plot-neighbors.json`, `similar-*.json`; стенд — `research/local/vectors/stand-content/`.
