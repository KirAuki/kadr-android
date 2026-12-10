# Итоговая проверка на test: kadr-rank-4 и полка «Открытия»

- **Дата:** 10 декабря 2026 года
- **Код:** коммит `97672b3` (ветка version-0.7), `RANKING_VERSION = kadr-rank-4`, контентные рёбра `9c209fa8ec2c`.
- **Вопрос:** подтверждаются ли на нетронутой части test выводы, сделанные на validation?

## План (записан и закоммичен до первого запуска на test)

Test до этого не запускался ни разу. Всего в нём 19 689 пользователей с отложенными положительными оценками, в validation — 19 643. Выборка та же, что для validation: 5000 пользователей, детерминированная по SHA-256 ID, по 2 сценария на пользователя.

**Метод не меняется после просмотра test.** Если гипотеза не подтвердится, это записывается как результат, без подбора параметров на test.

Команды выполняются по одному разу для каждой части (`$S` = `validation`, затем `test`):

```powershell
py -3 research/evaluate.py --split $S --users 5000 --workers 5                       # только для test: пакет приложения
$A = "popularity,knn,content,economy,full,adaptive,page2,top20,main+shelf@full,shelf-hybrid@full"
py -3 research/evaluate32.py --split $S --users 5000 --workers 5 --catalogs 100 --modes $A --tag=-final-app
py -3 research/evaluate32.py --split $S --users 5000 --workers 4 --catalogs 10 --modes adaptive,top20,main+shelf@full,shelf-hybrid@full,page2 --similar research/local/stand-content/film-similar.json --tag=-final-stand
py -3 research/paired.py research/local/ml32m-stand/$S-runs-final-app.csv adaptive:knn adaptive:full adaptive:economy main+shelf@full:top20 shelf-hybrid@full:page2
py -3 research/paired.py research/local/ml32m-stand/$S-runs-final-stand.csv main+shelf@full:top20 shelf-hybrid@full:page2
```

**Гипотезы.** «Подтверждено» означает, что знак парной разности тот же, что на validation, и разность больше 2 SE.

| # | Утверждение | На validation |
|---|---|---|
| H1 | Гибрид (авто) точнее соседей по оценкам: ΔNDCG@10 `adaptive − knn` > 0 | 0,0997 против 0,0963 (evaluate.py) |
| H2 | Авто не хуже полного бюджета: ΔNDCG@10 `adaptive − full` ≥ 0 (не меньше −2 SE) | 0,0997 против 0,0992 |
| H3 | Полка находит середину чаще, чем места 11–20: Δrecall середины `shelf-hybrid@full − page2` > 0 | 0,0579 против 0,0078 |
| H4 | Цена полки на 20 местах: `main+shelf@full − top20` даёт PSR < 0, голову < 0 и середину > 0 | −0,0182 ± 0,0010; −0,0427; +0,0434 |
| H5 | На стенде ≥10 полка добавляет хвост: Δrecall хвоста `main+shelf@full − top20` > 0 | +0,0034 ± 0,0015 (2,3 SE, слабое) |
| H6 | Гибрид намного лучше популярности и «Сюжета и людей» по NDCG@10 | 0,0997 против 0,0165 и 0,0327 |
