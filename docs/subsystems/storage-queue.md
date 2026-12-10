---
title: Storage and queue
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/db/
  - library/src/main/java/ru/wildberries/pub/analytics/event/
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/event/
  - library/src/test/java/ru/wildberries/pub/analytics/EventDeliveryEndToEndTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/WBAnalytics2InsertFailureTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/WBAnalytics2EventSizeLimitTest.kt
verified: ef28d55 2026-11-02
---

# Storage and queue

TL;DR: очередь событий — одна Room-таблица `EventEntity`, общая для всех экземпляров SDK. Читается с
головы `importance DESC, id ASC`, при переполнении режется с хвоста `importance ASC, id ASC`: important
уходят первыми и вытесняются последними. Каждое событие хранит свои `apiUrl` / `apiKey`. Сборка батча из
очереди — [batching.md](batching.md), вызов вытеснения — [send-loop.md](send-loop.md).

## Где в коде

Пути — от `library/src/main/java/ru/wildberries/pub/analytics/`.

- `db/WBAnalytics2Database.kt` → `WBAnalytics2Database`
- `db/WBAnalytics2Database.kt` → `EventEntity`
- `db/WBAnalytics2Database.kt` → `EventEntity.IMPORTANCE_HIGH`
- `event/EventsRepositoryImpl.kt` → `EventsRepositoryImpl.useEventsSequence`
- `db/WBAnalytics2Database.kt` → `AnalyticsEventsDao.getFirstApiData`
- `db/WBAnalytics2Database.kt` → `AnalyticsEventsDao.deleteEvents`
- `db/WBAnalytics2Database.kt` → `AnalyticsEventsDao.getEvictionCandidates`
- `db/WBAnalytics2Database.kt` → `AnalyticsEventsDao.getOversizedEvents`
- `db/WBAnalytics2Database.kt` → `SentInfoEntity`
- `db/WBAnalytics2Database.kt` → `SentInfoDao`
- `db/Migrations.kt` → `Migrations.all`
- `db/RoomTransactionRunner.kt` → `RoomTransactionRunner`
- `event/EventsRepositoryImpl.kt` → `EventsRepositoryImpl.deleteOldestEventsThatExceed`
- `event/EventsRepositoryImpl.kt` → `EventsRepositoryImpl.deleteOversizedEvents`
- `event/EventsRepositoryImpl.kt` → `EventsRepositoryImpl.awaitFirstApiData`
- `event/EventSequenceFromStatementMapper.kt` → `EventSequenceFromStatementMapper.mapToSequence`
- `event/EvictionResult.kt` → `EvictionResult`

## Как работает

1. Схема. `WBAnalytics2Database` (Room, версия 7, `exportSchema = true`) держит две таблицы: `EventEntity`
   и `SentInfoEntity` (одна строка счётчиков, [ADR 0006](../decisions/0006-shared-sent-info.md)).
   Файлы схемы лежат в `library/schemas/`.
2. Событие. `EventEntity` хранит `apiUrl`, `apiKey`, `name`, `sessionValue`, `time`, `extras` и `importance`:
   `IMPORTANCE_NORMAL` или `IMPORTANCE_HIGH`. Индекс `(importance DESC, id ASC)` совпадает с порядком чтения.
3. Запись. `EventsRepository.add` вставляет строку; путь до неё — [event-lifecycle.md](../architecture/event-lifecycle.md).
4. Чтение. `EventsRepository.useEventsSequence` вычитывает события с головы очереди одного `apiKey` + `apiUrl` через SQLiteStatement без `CursorWindow`;
   `EventSequenceFromStatementMapper` превращает его в закрываемую последовательность.
   `AnalyticsEventsDao.getFirstApiData` берёт `ApiData` первого события среди всех ключей.
5. Вытеснение. `EventsRepositoryImpl.deleteOldestEventsThatExceed(limit)` в одной транзакции считает строки;
   если их больше `limit`, собирает группы для диагностики (`getEvictionCandidates`) и удаляет лишние
   (`deleteEvents`) в порядке `importance ASC, id ASC`. Лимит — `WBA2Config.maxEventsInCache`
   (10 000 в `WBA2Config.Default`). Возвращает `EvictionResult` либо `null`, если превышения нет.
6. Вызов. Вытеснение запускает `SendAllAnalyticEventsOperation.sendBatch` после каждой ветки результата
   отправки под `sendBatchLock` ([send-loop.md](send-loop.md)); результат уходит в `QueueEvictionReporter`
   (маркер `wba_queue_eviction`, `removed_important` считается по тем же удалённым строкам).
7. Oversized. `deleteOversizedEvents(MAX_EVENT_EXTRAS_SIZE_IN_BYTES)` удаляет строки, у которых `extras`
   в байтах больше лимита. Такая строка не помещается в CursorWindow, и чтение батча падает. Вызывается
   из `BatchRepositoryImpl.getBatch` ([batching.md](batching.md)); на входе такие события отсекает
   `WBAnalytics2Impl` до записи.
8. Ошибка вставки. Исключение из `add` не останавливает consumer: событие потеряно, диагностика
   `INSERT_FAILED` уходит один раз на класс исключения.
9. Открытие. `fallbackToDestructiveMigration(true)` в `WBAnalytics2ServiceLocator`: если пути миграции
   нет, база пересоздаётся, очередь и `SentInfoEntity` теряются, нумерация начинается с 1.

## Инварианты

- Голова очереди — `importance DESC, id ASC`, хвост вытеснения — обратный порядок: important вытесняются
  последними. Тесты: `event/EventsRepositoryEvictionTest`, `EventDeliveryEndToEndTest`.
  Решение — [ADR 0003](../decisions/0003-eviction-order.md).
- Вытеснение не срабатывает при `count <= limit`, повторный вызов ничего не удаляет.
  Тест: `event/EventsRepositoryEvictionTest` (`returnsNullAndRemovesNothingWhenLimitIsNotExceeded`).
- Счёт, группы и удаление вытеснения идут в одной транзакции (`RoomTransactionRunner.withWriteTransaction`). Тест отсутствует.
- Событие, записанное с одним `apiUrl` / `apiKey`, читается только в батче этой пары; смена URL
  хостом очередь не перезаписывает. Тест отсутствует.
- Событие ровно на лимите extras сохраняется, больше — отбрасывается.
  Тест: `WBAnalytics2EventSizeLimitTest`.
- Сбой вставки не останавливает приём следующих событий. Тест: `WBAnalytics2InsertFailureTest`.
- События с `importance = 0` вытесняются как обычные, даже если сейчас то же имя логируется как important:
  приоритет хранится в строке на момент записи. Тест отсутствует.

## Ловушки

- DELETE с подзапросом без `ORDER BY` идёт по индексу `importance DESC` и сносит важные события первыми.
  Порядок в `deleteEvents` и `getEvictionCandidates` должен совпадать буква в букву, иначе
  `removed_important` в диагностике не совпадёт с реально удалённым.
- События с тестовым или локальным `apiUrl` остаются в очереди после перезапуска процесса: каждая строка
  несёт свои адрес и ключ. Голова очереди с недоступным адресом блокирует и остальные пары
  ([endpoint-fallback.md](endpoint-fallback.md)).
- Строки до схемы 6 получили `importance = 0` при миграции, строки до схемы 7 — `sessionValue = 0`
  (значения `defaultValue` в `EventEntity`).
- Деструктивная миграция молча обнуляет `batch_num` / `event_num`: дыры и дубли нумерации после неё — не
  потеря в пути, см. [delivery-guarantees.md](../architecture/delivery-guarantees.md).
- `Migrations.all` пуст: все переходы 3→7 — Room `AutoMigration`, ручных миграций нет.
- Размер extras считается в байтах `length(CAST(extras AS BLOB))`, а не в символах.

## Как менять

1. Новая колонка или таблица: изменить `EventEntity` / `SentInfoEntity`, поднять `version` в `@Database`,
   добавить `AutoMigration(from = N, to = N+1)` и закоммитить новый `library/schemas/.../N+1.json`.
   Для колонки задать `@ColumnInfo(defaultValue = ...)`, иначе автомиграция не соберётся.
2. Если авто-вариант невозможен (переименование, смена типа), добавить `Migration` в `Migrations.all` и
   тест миграции; без него сработает деструктивный путь и очередь пропадёт.
3. Новый запрос на удаление из очереди: сохранить порядок `importance ASC, id ASC` и тест на важные
   события в `EventsRepositoryEvictionTest`.
4. Менять порядок чтения вместе с индексом `EventEntity` и порядком вытеснения.

## См. также

- [batching.md](batching.md) — сборка батча и oversized при чтении.
- [send-loop.md](send-loop.md) — когда вызывается вытеснение.
- [ADR 0003](../decisions/0003-eviction-order.md) — почему important вытесняются последними.
- [invariants.md](../architecture/invariants.md#очередь-и-eviction), [delivery-guarantees.md](../architecture/delivery-guarantees.md).

## Открыто

- [идея] min/max дата удалённых событий в диагностике eviction и oversized.
