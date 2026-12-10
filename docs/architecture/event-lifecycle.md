---
title: Путь события
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/
verified: dff513f 2026-11-21
---

# Путь события

TL;DR: событие проходит приём (`logEvent`), ожидание gate, обогащение, проверку размера, запись в Room,
сборку батча, отправку и eviction. Событие удаляется из очереди только после ответа 200 или по явному
правилу потери (oversized, eviction, критический сбой). Номера `batch_num` / `event_num` растут
только при успешной отправке. Подробности гарантий доставки — [delivery-guarantees.md](delivery-guarantees.md).

## Где в коде

- `WBAnalytics2Impl.kt` → `WBAnalytics2Impl.enqueueEvent`
- `WBAnalytics2Impl.kt` → `WBAnalytics2Impl.channel`
- `CommonParametersGate.kt` → `CommonParametersGate.await`
- `EventEnricherRegistryImpl.kt` → `EventEnricherRegistryImpl.enrich`
- `WBAnalytics2.kt` → `MAX_EVENT_EXTRAS_SIZE_IN_BYTES`
- `event/EventsRepositoryImpl.kt` → `EventsRepositoryImpl.add`
- `event/EventsRepositoryImpl.kt` → `EventsRepositoryImpl.deleteOldestEventsThatExceed`
- `event/EventsRepositoryImpl.kt` → `EventsRepositoryImpl.useEventsSequence`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.getBatch`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.batchSent`
- `send/SendAllAnalyticEventsOperation.kt` → `SendAllAnalyticEventsOperation.sendBatch`
- `send/fallback/EndpointRoute.kt` → `EndpointRoute.onFailure`
- `transport/HttpTransport.kt` → `HttpTransport.send`

## Как работает

1. **Приём.** `logEvent` / `logImportantEvent` → `WBAnalytics2Impl.enqueueEvent`. Имя вне 1..120 символов
   (`MAX_EVENT_NAME_LENGTH`) — `IllegalArgumentException` вызывающему. При `isCollectionEnabled == false`
   событие отброшено молча.
2. **Снимок.** В момент вызова фиксируются время, `sessionValue`, `apiUrl`, `apiKey` и extras = общие параметры +
   явные параметры события (явные приоритетнее). Событие уходит в `Channel.UNLIMITED` через `trySend`;
   вызывающий поток не ждёт записи. Канал живёт в памяти: событие, не дошедшее до Room, теряется при
   смерти процесса и при `finish()`.
3. **Gate.** Consumer начинает работу после `CommonParametersGate.await`: пока не присвоены все
   `requiredCommonParameters`, события ждут в канале, но не дольше `REQUIRED_COMMON_PARAMETERS_TIMEOUT`.
   Задержка одноразовая; по таймауту события идут без недостающих ключей.
4. **Догон общих параметров.** `fillMissingCommonParameters` дописывает общие параметры, появившиеся после
   `logEvent`, только в отсутствующие ключи.
5. **Обогащение.** `EventEnricherRegistry.enrich` добавляет поля enrichers; существующие ключи не
   перезаписываются, сбой enricher пропускает только его поля. Реестр общий для всех экземпляров SDK.
6. **Лимит размера.** Если сериализованные extras (уже после обогащения) больше
   `MAX_EVENT_EXTRAS_SIZE_IN_BYTES`, событие отброшено и залогировано (первое с этим именем — как ошибка).
7. **Запись.** `EventsRepository.add` вставляет `EventEntity` в Room. Исключение вставки — событие потеряно,
   отправляется диагностика `INSERT_FAILED` (один раз на тип исключения), consumer продолжает работу.
8. **Очередь.** Событие лежит в таблице до отправки. Чтение отдаёт important первыми, eviction удаляет их
   последними (см. [инварианты](invariants.md), [storage-queue.md](../subsystems/storage-queue.md)). Дальше работает send loop ([send-loop](../subsystems/send-loop.md)):
   `SendAllAnalyticEventsOperation.execute` берёт `ApiData` первого события очереди среди всех ключей.
9. **Сборка батча.** `BatchRepositoryImpl.getBatch` читает события одного `apiKey` + `apiUrl` в пределах
   `BatchingConfig` (200 событий и 1 МиБ в `WBA2Config.Default`; минимум одно событие, [batching.md](../subsystems/batching.md)). Нумерация
   `batch_num` / `event_num` считается от `SentInfoEntity` на этот момент. Если чтение упало и в очереди
   есть oversized-строки, они удаляются (потеряны), чтение повторяется ([batching.md](../subsystems/batching.md)).
10. **Маршрут.** `EndpointRouter.routeFor` выбирает URL: основной или резервный, если хост уже переключён
    ([endpoint-fallback.md](../subsystems/endpoint-fallback.md)).
11. **Отправка.** `Transport.send` (по умолчанию `HttpTransport`); успех — только код 200. Любой другой код
    или исключение — повтор по `RetryPolicy` ([transport.md](../subsystems/transport.md)). После `FALLBACK_AFTER_FAILED_ATTEMPTS` недоступностей подряд
    при validated-сети `EndpointRoute.onFailure` переключает батч на резервный URL без паузы
    ([endpoint-fallback.md](../subsystems/endpoint-fallback.md)).
12. **Успех (200).** `BatchRepository.batchSent` в одной транзакции удаляет события и увеличивает
    счётчики `SentInfoEntity`.
13. **Неуспех.** Попытки исчерпаны — события остаются в очереди, диагностика `SEND_FAILED`. `execute` не завершается:
    пока в очереди есть события, он ждёт `delayBetweenBatches` и собирает батч заново (обычно то же начало очереди,
    те же номера; голова может смениться —
    [delivery-guarantees.md](delivery-guarantees.md#повторы-и-дубли)). Возможен дубль, если сервер принял запрос, а ответ потерян.
    `OutOfMemoryError` — `dropBatch`: события батча потеряны, счётчики не растут.
14. **Eviction.** После каждого обработанного батча (успех, неуспех, критический сбой)
    `deleteOldestEventsThatExceed(maxEventsInCache)` удаляет лишнее сверх `WBA2Config.Default.maxEventsInCache`
    (10 000): сначала самые старые обычные, important — в последнюю очередь.
15. **Дальше.** Пока в очереди есть события, цикл ждёт `delayBetweenBatches` и берёт следующий батч.

## Инварианты

Сводный список с символами и тестами — [invariants.md](invariants.md). Для пути события главное:
строки удаляются из очереди только на шагах 9, 12, 13, 14; нумерация меняется только на шаге 12.

## Ловушки

- Потерянное событие не оставляет следа в нумерации: `event_num` присваивается при сборке батча, поэтому
  потери на шагах 1–9 и 14 не видны по дырам. Как их искать — [delivery-guarantees.md](delivery-guarantees.md#дыры).
- Размер проверяется после обогащения: enricher может сделать событие oversized.
- Поток вызывающего видит ошибку только на шаге 1 (имя); всё остальное — только логи и диагностика.
- Постоянный не-200 ответ не удаляет события: тот же начальный отрезок очереди собирается и
  отправляется снова, пока eviction не вытеснит его.

## Чек-лист: почему событие могло не дойти

Колонка «Сигнал» — что остаётся в логах и у хоста; тексты — из кода.

- Выключен `isCollectionEnabled` или вызван `finish()` — шаги 1, 2. Сигнала нет.
- Процесс убит до записи в Room — шаг 2. Сигнала нет.
- Gate не открылся (событие ещё ждёт) — шаг 3. Сигнала нет.
- Extras больше лимита — шаг 6. Сигнал: первое событие с этим именем — `logFatal` (FATAL) с `Error("Event extras size exceeded
  <MAX_EVENT_EXTRAS_SIZE_IN_BYTES> bytes")` (детали `name`, `size`), повторные — `logWarn` «Event <name> dropped:
  extras size <size> exceeded <MAX_EVENT_EXTRAS_SIZE_IN_BYTES> bytes».
- Сбой вставки в Room — шаг 7. Сигнал: `wba_insert_failed`.
- Oversized-строка удалена при чтении батча — шаг 9. Сигнал: `logFatal` (FATAL) с `Error("Oversized event removed from
  database")` (детали `name`, `size`); перед ним `logWarn` «Batch size exceeded <maxBatchSizeInBites> bytes: count=…,
  heaviest=…, heaviestSize=…» при выходе за размер.
- Сервер отвечает не 200, события ещё в очереди — шаги 11, 13. Сигнал: `wba_send_failed`.
- Очередь переполнена, событие вытеснено — шаг 14. Сигнал: `wba_queue_eviction`.
- Критический сбой отправки (`OutOfMemoryError`) — шаг 13. Сигнал: `logFatal` (FATAL) с самим `OutOfMemoryError` и деталями
  `count`, `heaviest`, `heaviestSize`, `batchNumber`, `attempt`; второй FATAL — `Error("Critical failure in batch <N>")`
  с деталями `batchNumber`, `eventsCount`, `batchSize` (оба сигнала фиксирует `oomProducesTwoFatalsByDesign`).
- Дубль, а не потеря — шаг 13. Сигнала нет (сравнивать `local_time` копий).
- Фон: джоб не запущен или отложен ОС (OEM, Doze), force-stop, ребут теряет план — события ждут в очереди
  ([send-loop.md](../subsystems/send-loop.md#ловушки), [ADR 0004](../decisions/0004-huawei-background.md)). Сигнала нет.

Порядок расследования дыр и дублей и журнал разобранных причин — [loss-investigations.md](loss-investigations.md);
семантика доставки — [delivery-guarantees.md](delivery-guarantees.md).

Хост без собственного `logFatal` получает fatal-сигналы через default-делегирование в `logError`, ровно один раз
([diagnostics](../subsystems/diagnostics.md)).

Диагностические маркеры по этим случаям — [diagnostics](../subsystems/diagnostics.md).

## Как менять

1. Новый этап обработки до записи — в consumer-цепочку `WBAnalytics2Impl.init`, а не в `enqueueEvent`
   (он выполняется на потоке вызывающего).
2. Новое правило потери события — отдельный диагностический маркер и строка в чек-листе выше.
3. Менял порядок или момент удаления — обнови [invariants.md](invariants.md) и тесты
   `EventDeliveryEndToEndTest`, `SendAllAnalyticEventsOperationTests`.

## См. также

- [Инварианты](invariants.md)
- [Потоки и корутины](threading.md)
- [Обзор SDK](overview.md)
- [Гарантии доставки](delivery-guarantees.md)
- [Словарь](../GLOSSARY.md)

## Открыто

- [ожидает] Eviction на старте стратегии отправки, не только после попытки (`772197e`, ветка
  `bugfix/ANDR-111607_startup_eviction`).
