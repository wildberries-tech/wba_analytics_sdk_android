---
title: "ADR 0003: important вытесняются последними"
verified: 71a5c2c 2026-10-22
---

# ADR 0003: important вытесняются последними

Статус: принято (тег `1.0.60`, ANDR-111607).

## Контекст

- Очередь читается с головы `importance DESC, id ASC` ([storage-queue.md](../subsystems/storage-queue.md)):
  important отправляются первыми. Индекс `EventEntity` построен в этом же порядке.
- Вытеснение при переполнении `maxEventsInCache` делалось запросом `DELETE ... WHERE id IN (SELECT id ...
  LIMIT n)` без `ORDER BY`. SQLite брал строки по индексу, то есть с `importance DESC`, и удалял важные
  события первыми — при длительной недоступности сервера терялось самое ценное.
- Для расследований потерь нужны были факты вытеснения: сколько и каких событий удалено.

## Решение

- Вытеснять строго `ORDER BY importance ASC, id ASC`: сначала самые старые обычные, important — только
  когда обычных не осталось (`AnalyticsEventsDao.deleteEvents`).
- `getEvictionCandidates` выбирает те же строки тем же порядком; диагностика `wba_queue_eviction` с
  `removed_important` строится по ним.
- Вытеснение запускается после каждой ветки результата отправки ([send-loop.md](../subsystems/send-loop.md)).

## Последствия

- При переполнении и недоступном сервере important переживают обычные
  (тест: `EventDeliveryEndToEndTest.importantEventsSurviveOverflowWhileServerIsDown`).
- События с `importance = 0` (обычные, а также записанные до появления приоритета) вытесняются как
  обычные, даже если то же имя сейчас логируется как important: приоритет фиксируется при записи.
- Если очередь целиком состоит из important, вытесняются самые старые из них;
  `removed_important` > 0 — признак, что обычных уже не было.
- Порядок чтения и вытеснения должен меняться только вместе; правила — [invariants.md](../architecture/invariants.md#очередь-и-eviction).
