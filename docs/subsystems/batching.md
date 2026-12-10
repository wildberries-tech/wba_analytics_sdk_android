---
title: Batching
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/batch/
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/data/BatchRepositoryImplTests.kt
verified: ca2ad47 2026-11-19
---

# Batching

TL;DR: `BatchRepositoryImpl.getBatch` собирает из головы очереди события одного `apiKey` + `apiUrl` в
пределах `BatchingConfig`: не больше `maxEventsInBatch` событий и `maxBatchSizeInBites` байт, но минимум
одно событие. Номера `batch_num` / `event_num` берутся из `SentInfoEntity` на момент сборки и растут только
в `batchSent`. Если чтение упало на oversized-строке, она удаляется и чтение повторяется.

## Где в коде

Пути — от `library/src/main/java/ru/wildberries/pub/analytics/`.

- `batch/BatchRepository.kt` → `BatchRepository`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.getBatch`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.fulfillBatch`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.getSentInfo`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.logBatchSizeExceeded`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.batchSent`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.dropBatch`
- `batch/BatchingConfig.kt` → `BatchingConfig`
- `batch/BatchData.kt` → `BatchData`

## Как работает

1. `getBatch` читает `SentInfoEntity` в транзакции (`getSentInfo`); если строки нет, создаёт нулевую и
   делает `upsert`.
2. `fulfillBatch` формирует `Meta` с `batch_num = batchesSent + 1` и считает базовую длину пустого
   `BatchModel`.
3. Из `EventsRepository.useEventsSequence(apiData, maxEventsInBatch)` берутся события головы очереди этой
   пары ([storage-queue.md](storage-queue.md)). Каждому присваивается `event_num = eventsSent + 1 + позиция`.
4. Событие сериализуется в счётчик длины. Если длина достигла `maxBatchSizeInBites` и в батче уже есть
   события, цикл прерывается и пишется предупреждение `Batch size exceeded` (`count`, `heaviest`,
   `heaviestSize`). Первое событие кладётся без проверки лимита.
5. Лимиты по умолчанию (`WBA2Config.Default`): 200 событий и 1 МиБ в `BatchingConfig`.
6. Пустая выборка — `null`; иначе `BatchData` с `eventIds`, длиной тела и самым тяжёлым событием батча.
7. Если сборка бросила исключение (не отмену), `deleteOversizedEvents(MAX_EVENT_EXTRAS_SIZE_IN_BYTES)`
   удаляет строки с extras больше лимита, каждая логируется на уровне FATAL (`logFatal`) сообщением
   `Oversized event removed from database`;
   сборка повторяется один раз. Если oversized нет, исходная ошибка пробрасывается.
8. `batchSent` в одной транзакции удаляет события и увеличивает `SentInfoEntity`; `dropBatch` только удаляет
   события (счётчики не растут). Вызывающий — [send-loop.md](send-loop.md).

## Инварианты

- Размер батча ограничен `maxBatchSizeInBites`, кроме батча из одного события.
  Тест: `data/BatchRepositoryImplTests` (`Events less then maxEventsInBatch And more then maxBatchSizeInBites`).
- Сборка не меняет счётчики; пишет в БД только нулевую строку `SentInfoEntity` и удаление oversized (шаг 7).
  Повторная сборка того же начала очереди даёт те же номера. Тест отсутствует.
- Удаляются только oversized-строки; ошибка без них пробрасывается. Тест: `data/BatchRepositoryImplTests`
  (`Reading events fails because of an oversized row`, `Reading events fails and there are no oversized rows`).
- Пустая очередь — `null`. Тест: `data/BatchRepositoryImplTests` (`No events in store`).
- Первое событие превышающего размера уходит одно в батче. Тест отсутствует.

## Ловушки

- Лог `Batch size exceeded`: `heaviest` — самое тяжёлое среди вошедших в батч событий; событие, вызвавшее
  превышение, в лог не попадает.
- Любое исключение сборки (не только CursorWindow) запускает удаление oversized; если оно нашло строки, они
  потеряны безвозвратно.
- Размер меряется по сериализованным событиям (`ContentLengthCountingStream`); серверная граница размера тела —
  [ADR 0007](../decisions/0007-server-trust-boundary.md).

## Как менять

1. Лимиты батча — только через `BatchingConfig`.
2. Новое поле тела — в модели `BatchModel` / `Event` и сериализатор; нумерация остаётся в `fulfillBatch`.
3. Менять порядок или момент присвоения `batch_num` / `event_num` можно только вместе с
   [delivery-guarantees.md](../architecture/delivery-guarantees.md) и `SendAllAnalyticEventsOperationCounterTests`.

## См. также

- [storage-queue.md](storage-queue.md), [send-loop.md](send-loop.md).
- [event-lifecycle.md](../architecture/event-lifecycle.md), [invariants.md](../architecture/invariants.md).

## Открыто

- [ожидает] В лог превышения добавлены `overflow` / `overflowSize`, новое предупреждение
  `Single event batch exceeds`, `warnSafely`: исключение логгера хоста в `getBatch` больше не приводит к
  удалению событий (незакоммиченная правка `BatchRepositoryImpl`, ветка `bugfix/ANDR-111607_startup_eviction`).
- [ожидает] Лимит батча 200 КБ (патч ANDR-113218, не в git).
- [идея] min/max дата удалённых событий в диагностике eviction и oversized.
