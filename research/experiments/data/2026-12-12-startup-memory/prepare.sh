#!/bin/sh
# Подготовка эмулятора к замеру: отладочная сборка .qa заполняет демо-профиль (пункт есть только в debug),
# затем поверх неё ставится релизная сборка, подписанная тем же отладочным ключом; профиль сохраняется.
# Использование: sh prepare.sh DEBUG.apk RELEASE.apk
set -e
ADB="$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe"
HERE=$(dirname "$0")
export PYTHONIOENCODING=utf-8
"$ADB" uninstall ru.kadr.mobile.qa >/dev/null 2>&1 || true
"$ADB" install "$1"
"$ADB" shell am start -W -n ru.kadr.mobile.qa/ru.kadr.mobile.MainActivity >/dev/null
sleep 4
py -3 "$HERE/ui.py" tap "Пока посмотреть каталог" "Настройки" "Заполнить демо-профилем" "Заполнить" "Для вас"
sleep 3
"$ADB" install -r "$2"
"$ADB" shell am force-stop ru.kadr.mobile.qa
