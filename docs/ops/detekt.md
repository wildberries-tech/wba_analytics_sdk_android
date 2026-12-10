---
title: Detekt
covers:
  - config/detekt/detekt.yml
  - library/detekt-baseline.xml
  - splitter/detekt-baseline.xml
  - deviceid/detekt-baseline.xml
  - library/build.gradle.kts
verified: 2f4df5b 2026-10-22
---

# Detekt

TL;DR: статический анализ Kotlin настроен в модулях `library`, `splitter` и `deviceid`: плагин detekt,
формат-правила (`detekt-formatting`) и общий конфиг `config/detekt/detekt.yml`. Старые нарушения
заморожены в `<module>/detekt-baseline.xml`, всё новое проверяется строго (`maxIssues: 0`).

## Где в коде

- `<module>/build.gradle.kts` → `detekt`
- `config/detekt/detekt.yml` → `maxIssues`
- `<module>/detekt-baseline.xml` → замороженные нарушения

## Запуск

- Все модули: `./gradlew detekt`.
- Один модуль: `./gradlew :library:detekt` (HTML-отчёт — `library/build/reports/detekt/detekt.html`).
- Любое нарушение вне baseline (кроме исправимых форматтером, `excludeCorrectable: true`) валит сборку.

## Как настроено

- `buildUponDefaultConfig = true`, `allRules = false`: берутся правила detekt по умолчанию, поверх них
  `config/detekt/detekt.yml`. Редкие правила не включаются массово.
- Конфиг: `maxIssues: 0` и `excludeCorrectable: true` в секции `build`; правила документирования
  (`UndocumentedPublic*`, `CommentOver*`) отключены.
- Плагин форматирования — `detekt-formatting` (`detektPlugins` в `library/build.gradle.kts`), его версия
  совпадает с версией detekt из `gradle/libs.versions.toml`.
- `parallel = true`: файлы анализируются параллельно.

## Baseline

`library/detekt-baseline.xml` перечисляет нарушения, существовавшие при внедрении; detekt их пропускает.
Новый код в baseline не попадает.

## Ловушки

- Не добавляй новые записи в baseline руками и не прячь нарушения через `@Suppress`, если можно исправить.
- Исправил нарушения из baseline — перегенерируй файл, иначе исправленные записи остаются «мусором»:
  `./gradlew :library:detektBaseline`, затем закоммить `library/detekt-baseline.xml`.
- Перегенерация baseline фиксирует и новые нарушения: перед ней прогони `detekt` и убедись, что ты их не
  добавил.
- Правка `config/detekt/detekt.yml` меняет правила для всего SDK; не отключай правило ради одной правки.

## См. также

- [testing.md](testing.md) — тесты и статический анализ в CI
- [release.md](release.md) — проверки MR перед релизом
