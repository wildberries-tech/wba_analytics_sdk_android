---
title: Config
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/config/
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/send/
  - library/src/test/java/ru/wildberries/pub/analytics/data/
verified: 2f4df5b 2026-10-22
---

# Config

TL;DR: `WBA2Config` собирает задержки отправки, лимиты батча, размер очереди, политику повторов и транспорт.
Единственное значение — `WBA2Config.Default`, оно лежит в `StateFlow` внутри `ConfigRepositoryImpl`. Хост
подменить конфиг не может: фабрика его не принимает, `ConfigRepository` внутренний, а вызовов
`updateConfig` в production-коде нет.

## Где в коде

Пути — от `library/src/main/java/ru/wildberries/pub/analytics/`.

- `config/WBA2Config.kt` → `WBA2Config`
- `config/WBA2Config.kt` → `WBA2Config.Companion.Default`
- `config/SendingDelays.kt` → `SendingDelays`
- `config/RetryPolicy.kt` → `RetryPolicy`
- `config/RetryPolicy.kt` → `RetryPolicy.Exponential`
- `config/RetryPolicy.kt` → `RetryPolicy.NoRetry`
- `config/ConfigRepository.kt` → `ConfigRepository`
- `config/ConfigRepositoryImpl.kt` → `ConfigRepositoryImpl`

## Как работает

Поля `WBA2Config` и их потребители:

| Поле | Тип | Потребитель |
|---|---|---|
| `delays` | `SendingDelays` | `delayBetweenOperations` — `SendStrategy`; `initialDelay` — `WBAnalytics2SenderService`; `delayBetweenBatches` — `SendAllAnalyticEventsOperation` ([send-loop.md](send-loop.md)) |
| `batching` | `BatchingConfig` | `BatchRepositoryImpl.getBatch` ([batching.md](batching.md)) |
| `maxEventsInCache` | `Int` | `deleteOldestEventsThatExceed` ([storage-queue.md](storage-queue.md)) |
| `retryPolicy` | `RetryPolicy` | повторы одного батча в `SendAllAnalyticEventsOperation` |
| `transport` | `Transport` | отправка батча ([transport.md](transport.md)) |

1. `ConfigRepositoryImpl` стартует с `WBA2Config.Default` в `MutableStateFlow`.
2. `updateConfig` применяет лямбду `WBA2Config.() -> WBA2Config` через `StateFlow.update`.
3. `SendAllAnalyticEventsOperation` читает `config.value` один раз на запуск операции.
4. `WBAnalytics2SenderService` реагирует на смену конфига через `flatMapLatest` ([send-loop.md](send-loop.md)).
5. Значения `Default` — только в коде `WBA2Config.Default` и тестах; сюда числа не копируются.
   `SendingDelays.initialDelay` по умолчанию равен `delayBetweenOperations`, если не задан.
6. `RetryPolicy.Exponential` проверяет в `init`: `attempts > 0`, `base > 1`, `additional >= 0`;
   `NoRetry` не повторяет и даёт нулевую задержку.

Таймауты HTTP в `WBA2Config` не входят: они у `HttpTransport` ([transport.md](transport.md)).

## Инварианты

- Лимиты батча и очереди, задержки, повторы и транспорт — только в `WBA2Config.Default`; прочие пороги — константы
  (`FALLBACK_AFTER_FAILED_ATTEMPTS`, `MAX_EVENT_EXTRAS_SIZE_IN_BYTES`, `RestartPolicy`, `HEARTBEAT_INTERVAL_MS`) (тест отсутствует).
- `Exponential` отвергает некорректные параметры при создании (тест отсутствует).
- Конфиг считывается из `ConfigRepository`, а не хранится потребителями (тест отсутствует).

## Ловушки

- `WBA2Config`, `SendingDelays`, `RetryPolicy` публичные (часть бинарного API), хотя хост ими не пользуется;
  менять их конструкторы — ломать совместимость ([release.md](../ops/release.md)).
- Комментарий в `WBA2Config.Default` про общую длительность попыток расходится с формулой `nextDelay` ([send-loop.md](send-loop.md#ловушки)).
- Включить `NoRetry` или свой `RetryPolicy` в production нельзя: нет пути подмены.

## Как менять

1. Новый параметр: поле в `WBA2Config` (с значением в `Default`), потребитель читает его из `ConfigRepository.config`.
2. Тест потребителя задаёт конфиг явно; проверить `Default` отдельно не нужно.
3. Изменение `Default` меняет поведение у всех хостов: сверить с [delivery-guarantees.md](../architecture/delivery-guarantees.md) и [invariants.md](../architecture/invariants.md).
4. Чтобы дать хосту управление, потребуется новый параметр фабрики — решение по [public-api.md](public-api.md).

## См. также

- [send-loop.md](send-loop.md), [transport.md](transport.md), [batching.md](batching.md), [public-api.md](public-api.md)
