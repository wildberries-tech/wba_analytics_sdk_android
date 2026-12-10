---
title: Dev setup
covers:
  - settings.gradle.kts
  - gradle.properties
  - library/build.gradle.kts
verified: ef28d55 2026-11-02
---

# Dev setup

TL;DR: SDK разрабатывается вместе с хост-приложением через composite build: репозиторий SDK лежит
рядом с приложением, а `includeBuild` подменяет артефакт `ru.wildberries.pub:analytics` модулем
`:library`. Правки SDK видны в приложении без публикации в `library/releases`. Сборка SDK отдельно —
`./gradlew` в корне этого репозитория.

## Где в коде

- `settings.gradle.kts` → `rootProject` и список модулей (`library`, `deviceid`, `splitter`, `demoapp`)
- `gradle.properties` → `wb.analytics.version`, `wb.splitter.version`, `wb.deviceid.version`
- `library/build.gradle.kts` → `libraryVersion`

## Подключение SDK к хост-приложению

1. Клонировать репозиторий SDK рядом с репозиторием приложения.
2. В `settings.gradle.kts` приложения добавить `includeBuild("../wbanalytics2android-public")` с
   `dependencySubstitution`: модуль `ru.wildberries.pub:analytics` заменяется на `project(":library")`.
3. Условное подключение: в `gradle.properties` приложения — `wb.analytics.include=true`; при отсутствии
   или `false` берётся опубликованная версия из Maven-репозитория `library/releases`.
4. Собрать приложение: Gradle сначала соберёт SDK из исходников. Полный пример — в разделе
   «Разработка» файла [`README.md`](../../README.md).

## Сборка и проверки SDK

- Тесты: `./gradlew :library:testDebugUnitTest` ([testing.md](testing.md)).
- Тесты splitter/deviceid: `./gradlew :splitter:testDebugUnitTest :deviceid:testDebugUnitTest`.
- Статический анализ: `./gradlew detekt` ([detekt.md](detekt.md)).
- Версия локальной сборки — соответствующее свойство `wb.*.version` в `gradle.properties`
  ([release.md](release.md)).

## Проверка опубликованных артефактов

`demoapp` умеет резолвить опубликованные артефакты вместо project-зависимостей:

```bash
./gradlew :demoapp:assembleDebug -PdemoUsePublishedLibs=true
```

Перед этим опубликуйте нужные версии в `library/releases` ([release.md](release.md)).

## Ловушки окружения

- Репозитории зависимостей настроены в `settings.gradle.kts` (`pluginManagement` и
  `dependencyResolutionManagement`).
- Системный HTTP-прокси ломает резолв зависимостей в Gradle (ошибка `PKIX`). Запускать с
  `-Djava.net.useSystemProxies=false` (наблюдение по локальному окружению, не из кода).
- `dependencyResolutionManagement` в режиме `FAIL_ON_PROJECT_REPOS`: репозитории в `build.gradle.kts`
  модулей добавлять нельзя, только в `settings.gradle.kts`.
- Включены configuration cache и build cache (`gradle.properties`); при странностях после смены
  `includeBuild` или `wb.analytics.include` запустить с `--no-configuration-cache`.

## См. также

- [testing.md](testing.md)
- [detekt.md](detekt.md)
- [release.md](release.md)
