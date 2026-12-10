---
title: Endpoint fallback
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/Util.kt
  - library/src/main/java/ru/wildberries/pub/analytics/send/SendAllAnalyticEventsOperation.kt
  - library/src/main/java/ru/wildberries/pub/analytics/send/fallback/
  - library/src/main/java/ru/wildberries/pub/analytics/network/NetworkSnapshot.kt
  - library/src/main/java/ru/wildberries/pub/analytics/network/NetworkSnapshotProvider.kt
  - library/src/main/java/ru/wildberries/pub/analytics/diagnostics/EndpointFallbackReporter.kt
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/send/fallback/
  - library/src/test/java/ru/wildberries/pub/analytics/send/SendAllAnalyticEventsOperationFallbackTests.kt
  - library/src/test/java/ru/wildberries/pub/analytics/diagnostics/EndpointFallbackReporterTest.kt
verified: 2f4df5b 2026-10-22
---

# Endpoint fallback

TL;DR: интегратор передаёт `fallbackApiUrl` в `WBAnalytics2(...)`. Если `FALLBACK_AFTER_FAILED_ATTEMPTS` (3)
попыток одного батча подряд упали из-за недоступности хоста при рабочем интернете, хост переключается на
резервный URL до перезапуска процесса; обратно SDK сам не возвращается. Переключение идёт по `apiKey` и
пути URL, событиям в БД ничего не меняет. Решение и отвергнутые варианты — [ADR 0005](../decisions/0005-endpoint-fallback.md).

## Где в коде

Пути — от `library/src/main/java/ru/wildberries/pub/analytics/`.

- `Util.kt` → `WBAnalytics2`
- `send/fallback/EndpointFallback.kt` → `EndpointFallback.register`
- `send/fallback/EndpointFallback.kt` → `EndpointFallback.fallbackUrlOrNull`
- `send/fallback/EndpointFallback.kt` → `EndpointFallback.effectiveUrl`
- `send/fallback/EndpointFallback.kt` → `EndpointFallback.activate`
- `send/fallback/EndpointRouter.kt` → `EndpointRouter.routeFor`
- `send/fallback/EndpointRoute.kt` → `EndpointRoute.onFailure`
- `send/fallback/EndpointRoute.kt` → `EndpointRoute.failureAttributes`
- `send/fallback/FallbackTrigger.kt` → `FallbackTrigger.onFailure`
- `send/fallback/FallbackTrigger.kt` → `countsAsUnreachable`
- `send/fallback/FallbackTrigger.kt` → `FALLBACK_AFTER_FAILED_ATTEMPTS`
- `send/fallback/FallbackSwitch.kt` → `FallbackSwitch`
- `network/NetworkSnapshot.kt` → `NetworkSnapshot.hasInternet`
- `network/NetworkSnapshotProvider.kt` → `NetworkSnapshotProviderImpl.snapshot`
- `diagnostics/EndpointFallbackReporter.kt` → `EndpointFallbackReporter.report`
- `send/SendAllAnalyticEventsOperation.kt` → `SendAllAnalyticEventsOperation.sendBatch`

## Как работает

1. Регистрация. `WBAnalytics2(...)` вызывает `EndpointFallback.register(apiKey, fallbackApiUrl)`: резервный URL
   хранится в памяти по `apiKey`. `null` и пустая строка не делают ничего и не стирают URL, заданный раньше
   для этого ключа, поэтому второй инстанс без резерва переключение не выключит. Не URL или не https —
   `register` возвращает `false`, SDK пишет предупреждение в лог, URL игнорируется.
2. Применимость. `fallbackUrlOrNull` отдаёт резерв, только если его хост отличается от основного **и**
   `encodedPath` совпадает. Прокси-URL с другим путём (например, локализаций) не переключаются.
3. Маршрут. `SendAllAnalyticEventsOperation.sendBatch` на каждый батч берёт `EndpointRouter.routeFor`;
   `EndpointRoute` стартует с `EndpointFallback.effectiveUrl`: резервный URL, если хост уже в `activeHosts`,
   иначе основной (`apiUrl` события из БД).
4. Каждая неудачная попытка идёт в `EndpointRoute.onFailure` до проверки `RetryPolicy`. Если резерва нет
   или маршрут уже на резерве, ничего не меняется.
5. `FallbackTrigger.onFailure` считает неудачи подряд внутри цикла попыток одного батча. Засчитывается
   `IOException`, кроме `HttpStatusException` с кодом ниже 500 (`countsAsUnreachable`), и только если
   `NetworkSnapshot.hasInternet` (активная сеть `validated`). Иначе счётчик обнуляется. Порог —
   `FALLBACK_AFTER_FAILED_ATTEMPTS`.
6. Набран порог: `EndpointFallback.activate` кладёт хост в `activeHosts`. Возвращает `true` только первому
   вызову за процесс для хоста; остальные маршруты того же хоста переключения не повторяют.
7. После переключения `EndpointRoute.url` — резервный, `onFailure` возвращает `true`, и цикл делает
   следующую попытку **сразу**, без паузы `RetryPolicy`. Номер попытки общий с основным хостом; если
   переключение пришлось на последнюю попытку по бюджету, на резерв уходит ещё одна.
8. Следующие батчи этого хоста сразу идут на резерв (шаг 3), если для их `apiKey` резерв зарегистрирован и
   применим. Ключи без резерва остаются на основном URL.
9. Маркер `wba_endpoint_fallback` отправляется в момент переключения через `EndpointFallbackReporter`
   внутри `runCatching`: сбой диагностики отправку не ломает. Один раз за процесс на хост, потому что его
   гейтит `activate`. Поля маркера — в [diagnostics](diagnostics.md).
10. Если цикл всё равно кончился неуспехом, `wba_send_failed` дополняется `EndpointRoute.failureAttributes`:
    `host`, `endpoint` (`primary` или `fallback`) и состояние сети (`network`, `validated`).
11. Снимок сети `NetworkSnapshotProviderImpl.snapshot` читает `ConnectivityManager`; при исключении или
    отсутствии активной сети результат `validated = null`, то есть «интернета нет» для триггера.

## Инварианты

- Триггер не срабатывает на коды ниже 500 и без validated-сети; такая попытка обнуляет серию:
  `FallbackTriggerTest`.
- Резерв применим только при другом хосте и том же пути; `register(key, null)` и пустой URL не сбрасывают
  зарегистрированный; не-https отклоняется: `EndpointFallbackTest`.
- Маркер уходит один раз в момент переключения, повторный сбой на резерве второго не даёт; сбой провайдера
  сети маршрут не переключает и не роняет: `EndpointRouteTest`.
- Переключение живёт до рестарта процесса, затрагивает все ключи хоста с резервом, не затрагивает другие
  хосты: `EndpointFallbackTest`.
- Тот же батч уходит на резерв сразу и доставляется один раз; без резерва поведение прежнее:
  `SendAllAnalyticEventsOperationFallbackTests`.
- Сбой маркера не ломает отправку: `SendAllAnalyticEventsOperationCounterTests` (подробнее —
  [invariants.md](../architecture/invariants.md)).
- Атрибуты маркера: `EndpointFallbackReporterTest`.

## Ловушки

- **Head-of-line.** Голова очереди — `importance DESC, id ASC` (`AnalyticsEventsDao.getFirstApiData`), а не
  просто самое старое; `sendBatchLock` держится на все попытки ([send-loop.md](send-loop.md)). Инстанс без
  резерва в голове блокирует батчи инстанса с резервом: его хост не активируется, пока батч без резерва
  не уйдёт.
- **Таймаут как недоступность.** `SocketTimeoutException` — тоже `IOException`, поэтому три медленные
  загрузки уводят хост на резерв до рестарта. При `readTimeout` 45 с (`HttpTransport`) и режиме «принимает,
  но молчит» порог набирается за ≈ 3 × 45 с плюс две паузы `RetryPolicy` (4 и 4,75 с при `WBA2Config.Default`), то есть через ~2,4 мин.
  Расчёт по формуле, не замер.
- **Короткий 5xx.** Три ответа 5xx подряд при validated-сети переключают хост до рестарта, даже если
  основной домен оживёт через секунду.
- **Резерв не панацея.** SDK не знает, где находится резервный хост. В том же IP-пуле, что основной, он не
  спасёт от блокировки по IP/SNI; выбор домена — на стороне интеграции.
- **`RetryPolicy` меньше 3 попыток** (`NoRetry`, `attempts` < 3) переключение отключает: порог не набирается
  (`SendAllAnalyticEventsOperationFallbackTests`).
- **Состояние только в памяти.** После рестарта отправка снова идёт на основной хост, цикл набора порога
  начинается заново.

## Как менять

1. Порог и правило недоступности — только `FallbackTrigger`; поменяли — обновить `FallbackTriggerTest` и
   [ADR 0005](../decisions/0005-endpoint-fallback.md).
2. Новая причина «недоступности» должна проходить `countsAsUnreachable` и проверку validated-сети.
3. Не хранить переключение в БД: события хранят исходный `apiUrl`, подмена идёт на отправке.
4. Любая правка `sendBatch` — прогнать `SendAllAnalyticEventsOperationFallbackTests`.
5. Новые поля маркера — через `EndpointFallbackReporter` и `FallbackSwitch`, не обходя `runCatching`.
6. Сигнатуру `WBAnalytics2(...)` менять осторожно: параметры без `@JvmOverloads`, смена ломает бинарную
   совместимость (см. ADR).

## См. также

- [send-loop.md](send-loop.md) — цикл, `RetryPolicy`, замок отправки.
- [ADR 0005](../decisions/0005-endpoint-fallback.md) — почему так.
- [delivery-guarantees.md](../architecture/delivery-guarantees.md) — повторы и дубли.
- [invariants.md](../architecture/invariants.md) — общий список правил.
- [event-lifecycle.md](../architecture/event-lifecycle.md) — путь батча.
- [diagnostics](diagnostics.md) — каталог маркеров (`wba_endpoint_fallback`, `wba_send_failed`).

## Открыто

- Head-of-line наблюдался в приложении 2026-10-15 (внешнее наблюдение; теста в коде нет).
- [идея] Регистрировать резерв для всех инстансов хоста или менять порядок очереди (head-of-line).
- [идея] Не считать `SocketTimeoutException` недоступностью.
