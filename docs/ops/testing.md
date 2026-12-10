---
title: Testing
covers:
  - library/src/test/java/ru/wildberries/
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/EventDeliveryEndToEndTest.kt
verified: ef28d55 2026-11-02
---

# Testing

TL;DR: юнит-тесты SDK лежат в `library/src/test/java/ru/wildberries/` и зеркалят пакеты `main`.
Запускаются на JUnit Platform: основа — JUnit 5 (jupiter) и kotest-спеки; JUnit 4 через vintage —
только Robolectric-тесты (`@RunWith`). Для логики
отправки и батчей есть фейки `InMemory*`; сквозной сценарий с настоящей Room-БД — `EventDeliveryEndToEndTest`.
CI гоняет `:library:testDebugUnitTest` и `detekt`.

## Где в коде

Пути — от `library/src/test/java/ru/wildberries/pub/analytics/`.

- `EventDeliveryEndToEndTest.kt` → `EventDeliveryEndToEndTest`
- `data/InMemoryEventsRepository.kt` → `InMemoryEventsRepository`
- `db/InMemorySentInfoDao.kt` → `InMemorySentInfoDao`
- `TestTransactionRunner.kt` → `TestTransactionRunner`
- `utils/EventsFactory.kt` → `EventsFactory`
- `utils/TestLogger.kt` → `TestLogger`
- `NoOpWBAnalytics2Logger.kt` → `NoOpWBAnalytics2Logger`
- `Utils.kt` → `TestScopeFactory`
- `ProjectConfig.kt` → `ProjectConfig`

## Запуск

- Всё: `./gradlew :library:testDebugUnitTest :splitter:testDebugUnitTest :deviceid:testDebugUnitTest :demoapp:testDebugUnitTest`.
- Один класс или метод: `./gradlew :library:testDebugUnitTest --tests "ru.wildberries.pub.analytics.send.SendAllAnalyticEventsOperationTests"`;
  метод — через `.имяМетода` в конце фильтра.
- Статический анализ: `./gradlew detekt`.
- Robolectric скачивает зависимости из прокси-репозитория, заданного в `library/build.gradle.kts`
  (`robolectric.dependency.repo.url`).

## Структура

Тестовые пакеты повторяют пакеты `main`; какой доки принадлежит пакет — в [INDEX](../INDEX.md).
Особые места:

- `analytics/` (корень) — тесты публичного фасада `WBAnalytics2` (общие параметры, обогащение,
  лимит размера, сбой вставки) и общие хелперы `Utils.kt`.
- `analytics/utils/` и `analytics/data/` (кроме `BatchRepositoryImplTests`) — не тесты, а фикстуры и фейки.
- `analytics/send/`, `analytics/send/fallback/`, `analytics/diagnostics/`, `analytics/event/` — по подсистемам.
- `attribution/` — тесты модуля атрибуции.

## Фейки и хелперы: что брать

| Нужно | Брать | Где |
|---|---|---|
| Очередь событий без БД | `InMemoryEventsRepository` | `analytics/data/` |
| Счётчики `batch_num` / `event_num` без БД | `InMemorySentInfoDao` | `analytics/db/` |
| Транзакция-пустышка для репозиториев | `TestTransactionRunner` | `analytics/` |
| Готовые `EventEntity` | `EventsFactory.createEntities` / `createEntity` | `analytics/utils/` |
| Логгер, записывающий каналы в списки (не stdout) | `TestLogger` | `analytics/utils/` |
| База без `logStrategy` для легаси-сценариев | `RecordingLogger` | `analytics/utils/` |
| Хост, собранный против legacy `isEnabled` | `LegacyTestLogger` | `analytics/utils/` |
| Логгер с управляемым уровнем через mockk | `mockLogger(level)` | `analytics/utils/` |
| Логгер, молчащий (`LogLevel.OFF`) | `NoOpWBAnalytics2Logger` | `analytics/` |
| `BatchData`, `Meta`, `EndpointRouter`, дата | `testBatch`, `testMeta`, `testEndpointRouter`, `testDate` | `Utils.kt` |
| Виртуальное время в логе корутин | `TestCoroutineLogger`, `virtualTime` | `Utils.kt` |
| Скоуп сервиса отправки под `TestScope` | `TestScopeFactory` | `Utils.kt` |

Правило выбора: логика над репозиториями (отправка, батчи) — на `InMemory*`; всё, что зависит от SQL,
порядка вытеснения и миграций, — на `Room.inMemoryDatabaseBuilder` под Robolectric
(`EventsRepositoryEvictionTest`, `EventDeliveryEndToEndTest`). Фейк не воспроизводит SQL-семантику,
поэтому порядок вытеснения им не проверяется ([storage-queue.md](../subsystems/storage-queue.md)).

## E2E

`EventDeliveryEndToEndTest` (`@RunWith(AndroidJUnit4::class)`, `@Config(sdk = [34])`) собирает настоящий
стек: Room в памяти, `EventsRepositoryImpl`, `BatchRepositoryImpl`, `SendAllAnalyticEventsOperation`.
Подменены только `Transport` (запись доставленных батчей) и логгер. Проверяет порядок по важности,
сквозную нумерацию и вытеснение при переполнении. Новый сценарий потери/дубля начинай с него
([loss-investigations.md](../architecture/loss-investigations.md)).

## Ловушки

- Тест, бьющий в настоящий прод-эндпоинт, не коммитится: он шлёт реальный трафик из CI и разработческих
  машин и нестабилен по сети. Локальный эксперимент держи вне дерева либо с `@Ignore` и не добавляй в индекс git.
- Тесты смешивают jupiter (`org.junit.jupiter.api.Test`), kotest-спеки и `runBlocking`/`runTest`. JUnit 4
  (`org.junit.Test`) нужен только Robolectric-тестам с `@RunWith`, например `EventDeliveryEndToEndTest`;
  новый тест пиши в стиле соседних в том же пакете.
- `ProjectConfig` включает для kotest `testCoroutineDispatcher`: kotest-тесты идут на тестовом диспетчере корутин.
- Источник `sdk_version` в тестовых `Meta` — заглушка (`"sdkVersion"`); реальное происхождение —
  в [metadata.md](../subsystems/metadata.md).

## См. также

- [release.md](release.md) — что должно быть зелёным перед выпуском.
- [CONVENTIONS](../CONVENTIONS.md) — как документировать инвариант ссылкой на тест.
