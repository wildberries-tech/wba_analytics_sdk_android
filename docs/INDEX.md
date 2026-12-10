# База знаний SDK

Точка входа для агентов и разработчиков. Найди задачу или пакет в таблицах ниже и прочитай
указанный документ до правки кода. Формат документов — [`CONVENTIONS.md`](CONVENTIONS.md),
термины — [`GLOSSARY.md`](GLOSSARY.md).

## Хочу…

| Задача | Файл |
|---|---|
| Понять устройство SDK | [`architecture/overview.md`](architecture/overview.md) |
| Корутины / потоки | [`architecture/threading.md`](architecture/threading.md) |
| Разобрать путь события | [`architecture/event-lifecycle.md`](architecture/event-lifecycle.md) |
| Проверить, что правка не ломает правила | [`architecture/invariants.md`](architecture/invariants.md) |
| Дыры / дубли `batch_num` | [`architecture/delivery-guarantees.md`](architecture/delivery-guarantees.md) |
| Расследовать потерю / дубль | [`architecture/loss-investigations.md`](architecture/loss-investigations.md) |
| Отправка / ретраи / фон | [`subsystems/send-loop.md`](subsystems/send-loop.md) |
| Схема БД / миграция | [`subsystems/storage-queue.md`](subsystems/storage-queue.md) |
| Очередь переполнена / вытеснение | [`subsystems/storage-queue.md`](subsystems/storage-queue.md) |
| Размер батча | [`subsystems/batching.md`](subsystems/batching.md) |
| HTTP / заголовки / таймауты | [`subsystems/transport.md`](subsystems/transport.md) |
| Изменить публичный API | [`subsystems/public-api.md`](subsystems/public-api.md) |
| Обязательные common-параметры | [`subsystems/common-params-gate.md`](subsystems/common-params-gate.md) |
| Дефолты / конфиг | [`subsystems/config.md`](subsystems/config.md) |
| Добавить enricher | [`subsystems/enrichment.md`](subsystems/enrichment.md) |
| Что в `meta` батча / откуда поле | [`subsystems/metadata.md`](subsystems/metadata.md) |
| Сессия / device id / сеть | [`subsystems/metadata.md`](subsystems/metadata.md) |
| Device ID / стабильный id устройства | [`subsystems/deviceid.md`](subsystems/deviceid.md) |
| Автособытия (`first_open`, `heartbeat`) | [`subsystems/automatic-events.md`](subsystems/automatic-events.md) |
| Атрибуция / `app_install` / диплинк | [`subsystems/attribution.md`](subsystems/attribution.md) |
| A/B-эксперименты / `WBSplitter(...)` / опциональный `userId` | [`subsystems/splitter.md`](subsystems/splitter.md) |
| Резервный домен | [`subsystems/endpoint-fallback.md`](subsystems/endpoint-fallback.md) |
| Добавить маркер | [`subsystems/diagnostics.md`](subsystems/diagnostics.md) |
| Что значит `wba_*` | [`subsystems/diagnostics.md`](subsystems/diagnostics.md) |
| Написать / запустить тесты | [`ops/testing.md`](ops/testing.md) |
| Выпустить версию | [`ops/release.md`](ops/release.md) |
| Подготовить запись CHANGELOG | [`ops/changelog.md`](ops/changelog.md) |
| Запустить detekt / baseline | [`ops/detekt.md`](ops/detekt.md) |
| Подключить SDK к приложению локально | [`ops/dev-setup.md`](ops/dev-setup.md) |
| Найти решение (ADR) по номеру | [`decisions/README.md`](decisions/README.md) |
| Почему important вытесняются последними | [`decisions/0003-eviction-order.md`](decisions/0003-eviction-order.md) |
| Почему резерв по числу неудач | [`decisions/0005-endpoint-fallback.md`](decisions/0005-endpoint-fallback.md) |
| Почему фоновая отправка без дедлайна | [`decisions/0004-huawei-background.md`](decisions/0004-huawei-background.md) |
| Почему общий счётчик `SentInfo` | [`decisions/0006-shared-sent-info.md`](decisions/0006-shared-sent-info.md) |
| Почему SDK доверяет ответу 200 | [`decisions/0007-server-trust-boundary.md`](decisions/0007-server-trust-boundary.md) |
| Почему enricher не перезаписывает поля | [`decisions/0002-event-enricher.md`](decisions/0002-event-enricher.md) |
| Почему readTimeout 45 с | [`decisions/0008-read-timeout.md`](decisions/0008-read-timeout.md) |
| Почему заголовки на `okhttp3.Headers` | [`decisions/0001-headers-okhttp.md`](decisions/0001-headers-okhttp.md) |

## Пакет → документ

| Пакет | Файл |
|---|---|
| `ru/wildberries/pub/analytics` | [`subsystems/public-api.md`](subsystems/public-api.md) |
| `ru/wildberries/pub/WBAnalytics2` | [`subsystems/public-api.md`](subsystems/public-api.md) |
| `ru/wildberries/pub/analytics/config` | [`subsystems/config.md`](subsystems/config.md) |
| `ru/wildberries/pub/analytics/db` | [`subsystems/storage-queue.md`](subsystems/storage-queue.md) |
| `ru/wildberries/pub/analytics/event` | [`subsystems/storage-queue.md`](subsystems/storage-queue.md) |
| `ru/wildberries/pub/analytics/batch` | [`subsystems/batching.md`](subsystems/batching.md) |
| `ru/wildberries/pub/analytics/send` | [`subsystems/send-loop.md`](subsystems/send-loop.md) |
| `ru/wildberries/pub/analytics/send/fallback` | [`subsystems/endpoint-fallback.md`](subsystems/endpoint-fallback.md) |
| `ru/wildberries/pub/analytics/transport` | [`subsystems/transport.md`](subsystems/transport.md) |
| `ru/wildberries/pub/analytics/diagnostics` | [`subsystems/diagnostics.md`](subsystems/diagnostics.md) |
| `ru/wildberries/pub/analytics/device` | [`subsystems/metadata.md`](subsystems/metadata.md) |
| `deviceid` (модуль) | [`subsystems/deviceid.md`](subsystems/deviceid.md) |
| `ru/wildberries/pub/analytics/session` | [`subsystems/metadata.md`](subsystems/metadata.md) |
| `ru/wildberries/pub/analytics/network` | [`subsystems/metadata.md`](subsystems/metadata.md) |
| `ru/wildberries/pub/analytics/domain` | [`subsystems/metadata.md`](subsystems/metadata.md) |
| `ru/wildberries/pub/analytics/api` | [`subsystems/batching.md`](subsystems/batching.md) |
| `ru/wildberries/pub/analytics/util` | [`architecture/threading.md`](architecture/threading.md) |
| `ru/wildberries/pub/analytics/events` | [`subsystems/attribution.md`](subsystems/attribution.md) |
| `ru/wildberries/pub/analytics/automatic` | [`subsystems/automatic-events.md`](subsystems/automatic-events.md) |
| `ru/wildberries/pub/attribution/api` | [`subsystems/attribution.md`](subsystems/attribution.md) |
| `ru/wildberries/pub/attribution/impl/data` | [`subsystems/attribution.md`](subsystems/attribution.md) |
| `ru/wildberries/pub/attribution/impl/fingerprint` | [`subsystems/attribution.md`](subsystems/attribution.md) |
| `ru/wildberries/pub/attribution/impl/logger` | [`subsystems/attribution.md`](subsystems/attribution.md) |
| `ru/wildberries/pub/attribution/impl/tracker` | [`subsystems/attribution.md`](subsystems/attribution.md) |
| `ru/wildberries/pub/splitter/api` | [`subsystems/splitter.md`](subsystems/splitter.md) |
| `ru/wildberries/pub/splitter/impl` | [`subsystems/splitter.md`](subsystems/splitter.md) |
| `ru/wildberries/pub/splitter/impl/data` | [`subsystems/splitter.md`](subsystems/splitter.md) |

## Тесты → документ

| Тестовый пакет | Файл |
|---|---|
| `ru/wildberries/pub/analytics` | [`architecture/event-lifecycle.md`](architecture/event-lifecycle.md) |
| `ru/wildberries/pub/analytics/data` | [`subsystems/batching.md`](subsystems/batching.md) |
| `ru/wildberries/pub/analytics/db` | [`ops/testing.md`](ops/testing.md) |
| `ru/wildberries/pub/analytics/utils` | [`ops/testing.md`](ops/testing.md) |
| `ru/wildberries/pub/analytics/event` | [`subsystems/storage-queue.md`](subsystems/storage-queue.md) |
| `ru/wildberries/pub/analytics/send` | [`subsystems/send-loop.md`](subsystems/send-loop.md) |
| `ru/wildberries/pub/analytics/send/fallback` | [`subsystems/endpoint-fallback.md`](subsystems/endpoint-fallback.md) |
| `ru/wildberries/pub/analytics/transport` | [`subsystems/transport.md`](subsystems/transport.md) |
| `ru/wildberries/pub/analytics/diagnostics` | [`subsystems/diagnostics.md`](subsystems/diagnostics.md) |
| `ru/wildberries/pub/analytics/automatic` | [`subsystems/automatic-events.md`](subsystems/automatic-events.md) |
| `ru/wildberries/pub/analytics/device` | [`subsystems/metadata.md`](subsystems/metadata.md) |
| `deviceid/src/test/java/ru/wildberries/pub/analytics/device` | [`subsystems/deviceid.md`](subsystems/deviceid.md) |
| `ru/wildberries/pub/analytics/network` | [`subsystems/metadata.md`](subsystems/metadata.md) |
| `ru/wildberries/pub/analytics/session` | [`subsystems/metadata.md`](subsystems/metadata.md) |
| `ru/wildberries/pub/attribution/impl` | [`subsystems/attribution.md`](subsystems/attribution.md) |
| `ru/wildberries/pub/attribution/impl/data` | [`subsystems/attribution.md`](subsystems/attribution.md) |
| `ru/wildberries/pub/attribution/impl/tracker` | [`subsystems/attribution.md`](subsystems/attribution.md) |
| `ru/wildberries/pub/splitter/impl` | [`subsystems/splitter.md`](subsystems/splitter.md) |
| `ru/wildberries/pub/splitter/impl/data` | [`subsystems/splitter.md`](subsystems/splitter.md) |

## Прочее

- `CHANGELOG.md` — ведётся локально, не в git.
- [`../README.md`](../README.md) — документация для интеграторов SDK.
- [`CONVENTIONS.md`](CONVENTIONS.md) — правила оформления доков.
- [`GLOSSARY.md`](GLOSSARY.md) — словарь терминов.
