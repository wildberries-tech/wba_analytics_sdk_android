---
title: Release
covers:
  - gradle.properties
  - library/build.gradle.kts
  - splitter/build.gradle.kts
  - deviceid/build.gradle.kts
verified: 85126f5 2026-12-09
---

# Release

TL;DR: три независимых артефакта. `ru.wildberries.pub:analytics` (`:library`),
`ru.wildberries.pub:splitter` (`:splitter`) и `ru.wildberries.pub:analytics-deviceid` (`:deviceid`)
версионируются и публикуются отдельно. Версии задаются в `gradle.properties`; готовые артефакты
складываются в Maven-репозиторий внутри репозитория — `library/releases`. Порядок публикации:
сначала `deviceid`, затем `splitter`, затем `analytics` — POM двух последних ссылаются на
`analytics-deviceid`.

## Где в коде

Пути — от корня репозитория.

- `library/build.gradle.kts` → публикация `analytics`
- `splitter/build.gradle.kts` → публикация `splitter`
- `deviceid/build.gradle.kts` → публикация `analytics-deviceid`
- `gradle.properties` — `wb.analytics.version`, `wb.splitter.version`, `wb.deviceid.version`

## Откуда версия

| Артефакт | Модуль | Локально (`gradle.properties`) |
|---|---|---|
| `ru.wildberries.pub:analytics` | `:library` | `wb.analytics.version` |
| `ru.wildberries.pub:splitter` | `:splitter` | `wb.splitter.version` (`1.0.0`) |
| `ru.wildberries.pub:analytics-deviceid` | `:deviceid` | `wb.deviceid.version` (`1.0.0`) |

- `libraryVersion` попадает в `BuildConfig.LIBRARY_VERSION` и в `sdk_version` диагностики
  ([diagnostics.md](../subsystems/diagnostics.md)).
- Опубликованная версия immutable: не перезаписывайте каталог версии в `library/releases`.
  Любое изменение артефакта — новая версия в `gradle.properties`.

## Публикация

Публикация выполняется локально задачами `publishReleasePublicationToPublicRepository`; они пишут
AAR, sources JAR, POM и контрольные суммы в `library/releases/ru/wildberries/pub/...`.

```bash
# 1. deviceid — первым, на него ссылаются остальные POM
./gradlew :deviceid:publishReleasePublicationToPublicRepository
# 2. splitter
./gradlew :splitter:publishReleasePublicationToPublicRepository
# 3. аналитическая библиотека
./gradlew :library:publishReleasePublicationToPublicRepository
```

Перед публикацией прогоните проверки:

```bash
./gradlew :deviceid:testDebugUnitTest :splitter:testDebugUnitTest :library:testDebugUnitTest :demoapp:testDebugUnitTest
./gradlew detekt
./gradlew :deviceid:assembleRelease :splitter:assembleRelease :library:assembleRelease :demoapp:assembleDebug
```

## Порядок выпуска

1. Изменения проходят ревью и попадают в основную ветку.
2. Поднимите версии в `gradle.properties` и подготовьте запись CHANGELOG по [changelog.md](changelog.md).
3. Прогоните тесты, `detekt` и релизные сборки (см. выше).
4. Опубликуйте артефакты в порядке `deviceid` → `splitter` → `analytics`.
5. Обновите бейдж версии и ссылки на релиз в [`README.md`](../../README.md) / `README-en.md` и
   закоммитьте `library/releases`.

## Политика deviceid

- `1.0.0` — единственная публикация; регулярные релизы `analytics`/`splitter`
  версию deviceid не поднимают.
- Любое изменение модуля — новый `deviceid-<x.y.z>` (например `1.0.1`) отдельным ревью.
- `:library` подключает deviceid через `api` (compile scope в POM), `:splitter` — через
  `implementation` (runtime scope).

## Правила

- Версию в `gradle.properties` поднимайте только вместе с публикацией артефакта.
- Не коммитятся `CHANGELOG.md` (локальный файл) и тесты, бьющие в прод-эндпоинт
  ([testing.md](testing.md)).

## Ловушки

- Параметры публичной фабрики `WBAnalytics2(...)` объявлены без `@JvmOverloads`. Добавление, удаление или
  смена типа параметра меняет JVM-сигнатуру: бинарная совместимость теряется, приложению-хосту нужна
  пересборка. Такое изменение записывается в `CHANGELOG.md` как «Изменено» с пометкой про пересборку.
  Подробности — [endpoint-fallback.md](../subsystems/endpoint-fallback.md) и
  [0005](../decisions/0005-endpoint-fallback.md).
- Top-level фабрика splitter `WBSplitter(...)` заменила `WBSplitter.Factory` без shim: хосту нужна
  пересборка под `splitter-1.0.0`. Контракт — [splitter.md](../subsystems/splitter.md).
- Если опубликовать `analytics` раньше `analytics-deviceid`, хост получит зависимость на
  несуществующую координату и упадёт на резолве.

## См. также

- [testing.md](testing.md)
- [changelog.md](changelog.md)
- [deviceid.md](../subsystems/deviceid.md), [splitter.md](../subsystems/splitter.md)
