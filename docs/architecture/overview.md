---
title: Обзор SDK
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/
  - library/src/main/java/ru/wildberries/pub/WBAnalytics2/
verified: ef28d55 2026-11-02
---

# Обзор SDK

TL;DR: SDK живёт в модуле `library`. Публичная точка входа — фабрика `WBAnalytics2(...)`, она берёт
зависимости из единственного `WBAnalytics2ServiceLocator` процесса. События идут
`logEvent` → канал → Room → send loop → HTTP. Экземпляров `WBAnalytics2` может быть несколько
(разные `apiKey`), но БД, очередь отправки и send loop у них общие.

## Где в коде

- `WBAnalytics2.kt` → `WBAnalytics2`
- `WBAnalytics2Impl.kt` → `WBAnalytics2Impl`
- `WBAnalytics2ServiceLocator.kt` → `WBAnalytics2ServiceLocator`
- `Util.kt` → `wbAnalytics2CustomLogger`
- `send/WBAnalytics2SenderService.kt` → `WBAnalytics2SenderService`
- `FeatureInitializer.kt` → `FeatureInitializer`

## Как работает

### Пакеты

Корень `ru/wildberries/pub/analytics`. Подробности — в доках подсистем из колонки «Док».

| Пакет | Назначение | Док |
|---|---|---|
| `api` | модели тела запроса (`BatchModel`, `Event`, `Meta`, `JsonBody`) | [`subsystems/batching.md`](../subsystems/batching.md) |
| `automatic` | автособытия: установка, запуск, время активности | [`subsystems/automatic-events.md`](../subsystems/automatic-events.md) |
| `batch` | сборка батча из событий, `BatchingConfig` | [`subsystems/batching.md`](../subsystems/batching.md) |
| `config` | `WBA2Config`, задержки, retry | [config.md](../subsystems/config.md) |
| `db` | Room-база, DAO, миграции | [`subsystems/storage-queue.md`](../subsystems/storage-queue.md) |
| `device` | метаданные устройства, рекламный id | [`subsystems/metadata.md`](../subsystems/metadata.md) |
| `diagnostics` | `DiagnosticsReporter` и маркеры | [subsystems/diagnostics.md](../subsystems/diagnostics.md) |
| `domain` | `ApiData`, `MetaInfo`, `NetworkType` | [`subsystems/metadata.md`](../subsystems/metadata.md) |
| `event` | репозиторий событий | [`subsystems/storage-queue.md`](../subsystems/storage-queue.md) |
| `events` | расширение `logDeepLink` | [`subsystems/attribution.md`](../subsystems/attribution.md) |
| `network` | доступность сети, `NetworkSnapshotProvider` | [`subsystems/metadata.md`](../subsystems/metadata.md) |
| `send` | send loop, стратегии | [`subsystems/send-loop.md`](../subsystems/send-loop.md) |
| `send/fallback` | резервный endpoint | [`subsystems/endpoint-fallback.md`](../subsystems/endpoint-fallback.md) |
| `session` | `SessionProvider` | [`subsystems/metadata.md`](../subsystems/metadata.md) |
| `transport` | HTTP, `CustomHeadersRepository` | [`subsystems/transport.md`](../subsystems/transport.md) |
| `util` | часы, генератор id, `ProcessForegroundDataProvider` | [`architecture/threading.md`](threading.md) |

Вне корня: `ru/wildberries/pub/attribution/{api,impl/*}` — проверка атрибуции ([`subsystems/attribution.md`](../subsystems/attribution.md)),
`ru/wildberries/pub/WBAnalytics2` — `FeatureInitializer` для AndroidX Startup.

### Граф ServiceLocator

`buildInstance` регистрирует провайдеры; экземпляр создаётся лениво при первом `get`
(`WBAnalytics2ServiceLocator.get`, под `synchronized`). Кто кого использует:

- `Context`, `Clock`, `WBAnalytics2Logger`, `CoroutineScopeFactory` — готовые экземпляры.
- `WBAnalytics2Database` → `eventsDao`, `sentInfoDao`, `TransactionRunner`.
- `EventsRepository` ← `eventsDao`, `db`.
- `BatchRepository` ← `MetadataCollector`, `TransactionRunner`, `EventsRepository`, `sentInfoDao`.
- `MetadataCollector` ← `WBDeviceInfoProvider`, `WBMarketingModelProvider`, `SystemLocaleProvider`,
  `AdIdProvider`, `AutomaticEventsApiKeyRegistry`.
- `SendAllAnalyticEventsOperation` ← `EventsRepository`, `BatchRepository`, `ConfigRepository`,
  `CustomHeadersRepository`, `QueueEvictionReporter`, `DiagnosticsReporter`, `EndpointRouter`.
- `EndpointRouter` ← `EndpointFallback`, `NetworkSnapshotProvider`, `EndpointFallbackReporter`.
- `SendStrategyProvider` ← `EventsRepository`, `NetworkAvailabilitySource`,
  `SendAllAnalyticEventsOperation`, `SendOperationScheduler`, `ProcessForegroundDataProvider`.
- `WBAnalytics2SenderService` ← `ConfigRepository`, `SendStrategyProvider`, `DiagnosticsReporter`, `RestartPolicy`.

### Жизненный цикл

1. AndroidX Startup создаёт `FeatureInitializer` (запись в манифесте `library`).
2. `FeatureInitializer.create` вызывает `WBAnalytics2ServiceLocator.getInstance` на потоке Startup,
   затем в `GlobalScope` на `Dispatchers.Default` запрашивает `WBAnalytics2SenderService`.
3. Конструктор `WBAnalytics2SenderService` запускает send loop: `config` → задержка `initialDelay` →
   `SendStrategyProvider.strategy` → выполнение стратегии. Сбой перезапускает цикл (`RestartPolicy`).
4. Хост вызывает фабрику `WBAnalytics2(context, apiKey, ...)`: проверяет аргументы, регистрирует резервный URL
   в `EndpointFallback`, создаёт `WBAnalytics2Impl`, запускает стратегию атрибуции.
5. `WBAnalytics2Impl` в `init` поднимает consumer канала событий и автособытия (`AutomaticEventsStrategy.start`).
6. `finish()` останавливает scope, канал, общие параметры и автособытия этого экземпляра, но очищает **общий**
   реестр enrichers — у всех экземпляров процесса. Send loop и сервис-локатор продолжают работать.

### Несколько экземпляров

Фабрика `WBAnalytics2(...)` каждый раз создаёт новый `WBAnalytics2Impl` с собственным `apiKey`, но все
зависимости берёт из одного `WBAnalytics2ServiceLocator.getInstance`. Поэтому общие: база Room
(`WBAnalytics2Database`), очередь событий, send loop, `CustomHeadersRepository`, `EventEnricherRegistry`.
События различаются полем `apiKey` в `EventEntity`. Фабрика и перегрузки — в [public-api.md](../subsystems/public-api.md), счётчик батчей — в [ADR 0006](../decisions/0006-shared-sent-info.md).

## Инварианты

- Сервис-локатор один на процесс: `WBAnalytics2ServiceLocator.getInstance` с double-checked locking
  (тест отсутствует).
- Каждый тип создаётся не более одного раза: `get` держит `synchronized(map)` на время вызова провайдера
  (тест отсутствует).
- Send loop запускается Startup, а не фабрикой `WBAnalytics2(...)` (тест отсутствует).
- После `finish()` события экземпляра не сохраняются: канал отменён (`WBAnalytics2Impl.finish`),
  повторное включение `isCollectionEnabled` его не оживляет (тест отсутствует).

## Ловушки

- Эффект `setCustomHeader` и `addEventEnricher` касается всех экземпляров: репозиторий и реестр общие.
- Провайдеры в `buildInstance` выполняются под блокировкой `get`; тяжёлую работу в провайдере
  делать нельзя — `AdIdProvider` откладывает её в свой scope.
- Пакет `api` — внутренние модели тела запроса, а не публичный API; публичный интерфейс — `WBAnalytics2` в корне.

## Как менять

1. Новая зависимость — `bind { ... }` в `buildInstance`, получение через `it.get()`.
2. Новый публичный параметр фабрики — в `Util.kt`, с сохранением перегрузок.
3. Новая фоновая работа — scope только через `CoroutineScopeFactory`, см. [threading](threading.md).

## См. также

- [Потоки и корутины](threading.md)
- [Словарь](../GLOSSARY.md)
- [Правила доков](../CONVENTIONS.md)
