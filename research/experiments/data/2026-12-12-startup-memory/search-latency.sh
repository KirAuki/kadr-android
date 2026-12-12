#!/bin/sh
# Кадры при вводе в поиск каталога: первая буква (строится поисковый текст 11 198 фильмов) и следующие.
# Использование: sh search-latency.sh ИМЯ-ТРАССЫ
set -e
export MSYS_NO_PATHCONV=1 PYTHONIOENCODING=utf-8
ADB="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
HERE=$(dirname "$0")
"$ADB" shell am force-stop ru.kadr.mobile.qa; sleep 2
"$ADB" shell am start -W -n ru.kadr.mobile.qa/ru.kadr.mobile.MainActivity >/dev/null; sleep 4
py -3 "$HERE/ui.py" tap "Каталог" "Фильмы, люди, сюжеты"
sleep 2
"$ADB" shell "echo 'buffers { size_kb: 32768 } data_sources { config { name: \"linux.process_stats\" process_stats_config { scan_all_processes_on_start: true } } } data_sources { config { name: \"linux.ftrace\" ftrace_config { ftrace_events: \"sched/sched_switch\" atrace_categories: \"view\" atrace_categories: \"gfx\" atrace_categories: \"input\" atrace_categories: \"dalvik\" atrace_apps: \"ru.kadr.mobile.qa\" } } } duration_ms: 9000' | perfetto --txt -c - -o /data/misc/perfetto-traces/kadr-search.perfetto-trace --background-wait"
sleep 1
for letter in m a t r; do "$ADB" shell input text $letter; sleep 1.5; done
sleep 3
"$ADB" pull /data/misc/perfetto-traces/kadr-search.perfetto-trace "$1"
