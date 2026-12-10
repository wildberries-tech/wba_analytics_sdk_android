---
title: Attribution
covers:
  - library/src/main/java/ru/wildberries/pub/attribution/
  - library/src/main/java/ru/wildberries/pub/analytics/events/
tests:
  - library/src/test/java/ru/wildberries/pub/attribution/
verified: dfbc1c3 2026-10-22
---

# Attribution

TL;DR: при первом запуске SDK один раз отправляет отпечаток устройства на сервис атрибуции отдельным HTTP-запросом
(не через очередь событий), получает данные о рекламной ссылке и логирует `app_install`. Подсистема делится на
`api` (публичное) и `impl` (внутреннее). Ссылки-переходы (`dynamic_link_app_open`, `dynamic_push_app_open`) — отдельные
события, их шлёт хост.

## Где в коде

- `api/AttributionStrategy.kt` → `AttributionStrategy.HandleLinkOnAttribution`
- `api/AttributionStrategy.kt` → `AttributionStrategy.NotCheckAttribution`
- `api/WBAttributionTracker.kt` → `WBAttributionTracker.checkAttribution`
- `api/WBAttributionTracker.kt` → `WBAttributionTracker.Factory`
- `api/AttributionData.kt` → `AttributionData`
- `impl/tracker/WBAttributionTrackerImpl.kt` → `WBAttributionTrackerImpl.checkAttribution`
- `impl/data/AttributionDataSourceImpl.kt` → `AttributionDataSourceImpl.getAttributionResult`
- `impl/data/AttributionDataSourceImpl.kt` → `AttributionDataSourceImpl.createOkHttpClient`
- `impl/data/AttributionDataDto.kt` → `AttributionDataSerializer`
- `impl/data/AttributionResultDto.kt` → `AttributionResultDto`
- `impl/fingerprint/DeviceFingerprintCollector.kt` → `DeviceFingerprintCollector.collect`
- `impl/fingerprint/DeviceFingerprintDto.kt` → `DeviceFingerprintDto`
- `impl/logger/SystemAttributionLogger.kt` → `SystemAttributionLogger`
- `impl/logger/NoOpAttributionLogger.kt` → `NoOpAttributionLogger`
- `../analytics/events/Events.kt` → `logDeepLink`

Пути — от `library/src/main/java/ru/wildberries/pub/attribution/`.

## Как работает

### api и impl

В `api` — публичные `AttributionStrategy`, `WBAttributionTracker`, `AttributionData` и `internal` `WBAttributionLogger`.
`impl` — реализации (`tracker`, `data`, `fingerprint`, `logger`), снаружи недоступные. `WBAttributionTracker.Factory.create`
собирает трекер: логгер (`SystemAttributionLogger` при `withSystemLogs`, иначе `NoOpAttributionLogger`) и `AttributionDataSourceImpl`.

### Стратегии

- `NotCheckAttribution` (по умолчанию в фабрике `WBAnalytics2`) — ничего не делает.
- `HandleLinkOnAttribution(handleLink)` — фабрика `WBAnalytics2(...)` вызывает `execute` после создания экземпляра:
  в scope от `CoroutineScopeFactory` создаёт трекер и вызывает `checkAttribution`; `handleLink` получает `AttributionData.link`, если он есть.
- Перегрузка с `isAttributionTrackingEnabled` и `handleAttributionLink` выбирает одну из двух стратегий ([public-api.md](public-api.md)).

### Проверка атрибуции

1. `WBAttributionTrackerImpl.checkAttribution`: если `isAttributionChecked()` (флаг в `SharedPreferences`) — выходит.
2. `getAttributionResult` на `Dispatchers.IO`: собирает `DeviceFingerprintDto` (разрешение, платформа, язык, часовой пояс, версия ОС без ведущих нулей, `pixel_ratio`).
3. Если данные уже сохранены в `SharedPreferences` (`attributionData`) — берёт их, иначе делает запрос.
4. Запрос: `POST` `JsonBody(fingerprint)` на `ATTRIBUTION_URL` (`wildtracker.wb.ru/fingerprint/check`), минуя очередь событий.
5. Ответ 2xx — JSON-объект сохраняется; `404` — данных нет (`null`); иной код — `IOException`.
6. Данные декодируются `AttributionDataSerializer` в `AttributionDataDto`: `counterId`, `link`, остальные поля — в `otherFields`.
7. При наличии данных вызывается `onResult(AttributionData)` — до логирования события.
8. `logEvent("app_install", AttributionResultDto)` — поля `fingerprint_gathered` и `user_attributes`.
9. `setAttributionChecked()` — только после успешного прохода; любое исключение логируется и флаг не ставится, проверка повторится при следующем запуске.

### Отдельный клиент

`AttributionDataSourceImpl.createOkHttpClient` создаёт клиент на каждый запрос с `HttpTimeouts()` по умолчанию и
`ConnectionPool(0, 5, SECONDS)`. Клиент не общий с `HttpTransport`; подробности и причина пула — в [transport.md](transport.md).
Резервный домен ([endpoint-fallback.md](endpoint-fallback.md)) на этот запрос не действует.

### Сценарии переходов

- `dynamic_link_app_open`: расширение `WBAnalytics2.logDeepLink(uri)` из `analytics/events` отправляет `{"link": uri}`.
- `dynamic_push_app_open` (по README): в коде библиотеки ни расширения, ни константы нет; хост сам вызывает `logEvent` с параметрами `link` и `push`.
- Оба события — обычные, идут через очередь ([event-lifecycle.md](../architecture/event-lifecycle.md)); от `AttributionStrategy` не зависят.

## Инварианты

- Проверка выполняется не более одного успешного раза на установку (флаг `isAttributionChecked`). Тест: `WBAttributionTrackerTests`.
- `app_install` логируется ровно один раз при успешной проверке, `onResult` — с теми же данными. Тест: `WBAttributionTrackerTests`.
- Сериализация `AttributionData` обратима, неизвестные поля сохраняются в `otherFields`. Тест: `AttributionDataSerializeTests`.
- Отсутствие данных (`404`) не мешает логированию `app_install` и установке флага (тест отсутствует).
- Запрос атрибуции не проходит через `HttpTransport`, очередь и `EndpointRouter` (тест отсутствует).

## Ловушки

- `onResult` вызывается до `app_install`: падение `handleLink` прерывает проверку, флаг не ставится, при следующем запуске будет повтор и повторный `onResult`.
- Сетевая ошибка не фиксируется как «проверено» — каждый запуск без сети повторяет запрос.
- Закешированные данные берутся без запроса: смена fingerprint не вызывает повторного запроса.
- `decodeAttributionDataJson` при ошибке разбора возвращает `null`: `onResult(null)` вызывается, даже если данные получены (тест отсутствует).
- Таймаут чтения запроса — 5 с (дефолт `HttpTimeouts`), в отличие от батчей ([ADR 0008](../decisions/0008-read-timeout.md)).
- `README` упоминает `logPushOpen` и параметр `referrerUrl` у `logDeepLink`; в коде этого нет (`dynamic_push_app_open` тоже описан только в README).

## Как менять

1. Новое поле отпечатка — `DeviceFingerprintDto` (`@SerialName`) и `DeviceFingerprintCollector.collect`; согласовать с сервисом.
2. Новая стратегия — наследник `AttributionStrategy` с `execute`; публичная, поэтому менять осторожно ([public-api.md](public-api.md)).
3. Менять клиент в `createOkHttpClient` — вместе с `HttpTransport` ([transport.md](transport.md)).
4. Тесты — на `AttributionDataSource` подставляется фейк (см. `WBAttributionTrackerTests`).

## См. также

- [transport.md](transport.md) · [public-api.md](public-api.md) · [Словарь](../GLOSSARY.md)
