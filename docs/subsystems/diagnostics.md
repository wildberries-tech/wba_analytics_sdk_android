---
title: Diagnostics
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/diagnostics/
  - library/src/main/java/ru/wildberries/pub/analytics/network/NetworkSnapshot.kt
  - library/src/main/java/ru/wildberries/pub/analytics/LogLevel.kt
  - library/src/main/java/ru/wildberries/pub/analytics/PlatformLog.kt
  - library/src/main/java/ru/wildberries/pub/analytics/LogStrategy.kt
  - library/src/main/java/ru/wildberries/pub/analytics/WBAnalytics2Logger.kt
  - library/src/main/java/ru/wildberries/pub/analytics/WBAnalytics2LoggerImpl.kt
  - library/src/main/java/ru/wildberries/pub/analytics/WBAnalytics2Impl.kt
  - library/src/main/java/ru/wildberries/pub/analytics/send/SendAllAnalyticEventsOperation.kt
  - library/src/main/java/ru/wildberries/pub/analytics/send/WBAnalytics2SenderService.kt
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/diagnostics/
  - library/src/test/java/ru/wildberries/pub/analytics/WBAnalytics2LoggerTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/LogLevelPlatformResolutionTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/WBAnalytics2InsertFailureTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/send/WBAnalytics2SenderServiceSupervisionTest.kt
verified: af52cdd 2026-11-22
---

# Diagnostics

TL;DR: SDK сообщает о сбоях «маркерами» `wba_*` через `WBAnalytics2Logger` хоста: FATAL (потеря) — `logFatal`,
ERROR — `logError`, WARN — строкой `logWarn`. Один `DiagnosticsReporter` не бросает исключений; маркеров нет
при `!log.isLoggable(FATAL|ERROR|WARN)` (см. [Уровни логирования](#уровни-логирования)).

## Где в коде

- `diagnostics/DiagnosticMarker.kt` → `DiagnosticMarker`
- `diagnostics/DiagnosticAttributes.kt` → `DiagnosticAttributes`
- `diagnostics/DiagnosticValues.kt` → `toDiagnosticAttributes`
- `diagnostics/DiagnosticValues.kt` → `toAttributeValue`
- `diagnostics/DiagnosticsReporter.kt` → `DiagnosticsReporter.report`
- `diagnostics/QueueEvictionReporter.kt` → `QueueEvictionReporter.report`
- `diagnostics/EndpointFallbackReporter.kt` → `EndpointFallbackReporter.report`
- `network/NetworkSnapshot.kt` → `NetworkSnapshot`
- `LogLevel.kt` → `LogLevel`; `PlatformLog.kt` → `isLoggableOnPlatform`, `platformPriority`, `platformLogStrategy`, `disabledLogStrategy`; `LogStrategy.kt` → `LogStrategy`, `LevelAwareLogStrategy`
- `WBAnalytics2Logger.kt` → `WBAnalytics2Logger`, `isLoggable`, `logInfo`, `logFatal`
- `WBAnalytics2LoggerImpl.kt` → `WBAnalytics2LoggerImpl`
- `WBAnalytics2Impl.kt` → `WBAnalytics2Impl.reportInsertFailed`
- `send/SendAllAnalyticEventsOperation.kt` → `SendAllAnalyticEventsOperation.sendFailureAttributes`
- `send/WBAnalytics2SenderService.kt` → `WBAnalytics2SenderService`

## Каталог маркеров

| Маркер | Уровень | Когда | Ключевые атрибуты | Вызов |
|---|---|---|---|---|
| `wba_queue_eviction` | FATAL | Очередь превысила лимит, строки удалены | `op_id`, `time`, `limit`, `size_before`, `size_after`, `removed`, `removed_important`, `groups`, `other_groups`, `other_count` | `QueueEvictionReporter.report` из `SendAllAnalyticEventsOperation` после обработки результата отправки |
| `wba_insert_failed` | FATAL | Событие не записано в БД (исключение в consumer-цепочке) | `name`, `exception` | `WBAnalytics2Impl.reportInsertFailed` |
| `wba_send_failed` | WARN | Батч не отправлен (`SendResult.Fail`), события остались | `code`, `exception`, `error`, `attempts`, `events`, `batch_number`, `batch_size`, `host`, `endpoint`, `network`, `validated` | `SendAllAnalyticEventsOperation` |
| `wba_endpoint_fallback` | ERROR | Переключение на резервный URL | `primary_host`, `fallback_host`, `code`, `exception`, `error`, `attempt`, `batch_number`, `network`, `validated` | `EndpointFallbackReporter.report` |
| `wba_send_loop_restarted` | WARN | Цикл отправки упал и перезапускается | `exception`, `attempt` | `WBAnalytics2SenderService` (`retryWhen`) |

Уровень и id берутся только из `DiagnosticMarker`: `FATAL` — подтверждённая потеря (событие или батч удалены
либо не записаны), `ERROR` — деградация без потери, `WARN` — ошибка с сохранением событий. `code` есть, если
причина — `HttpStatusException`; `error` — сообщение исключения (у `wba_endpoint_fallback` — ошибка 3-й попытки),
обрезанное `toAttributeValue` до 200 символов (`MAX_ATTRIBUTE_LENGTH`). `batch_number` здесь — имя атрибута маркера; на проводе счётчик называется `batch_num`
(см. [delivery-guarantees](../architecture/delivery-guarantees.md)).

Подробности по маркерам:

- `wba_queue_eviction` — `groups` это топ `MAX_GROUPS` (20) групп `имя:важность=число`, остальные
  свёрнуты в `other_groups`/`other_count`. Порядок вытеснения — [storage-queue](storage-queue.md).
- `wba_insert_failed` — один раз на класс исключения за жизнь `WBAnalytics2Impl` (`reportedInsertFailures`).
  Повторы того же класса молчат.
- `wba_send_failed` — `host` и `endpoint` (`primary`/`fallback`) добавляет `EndpointRoute.failureAttributes`,
  см. [endpoint-fallback](endpoint-fallback.md); цикл попыток — [send-loop](send-loop.md). Одна запись на исход
  батча, а не `logException` на каждую попытку.
- `wba_endpoint_fallback` — один раз за процесс на хост (гейтит `EndpointFallback.activate`).
- `wba_send_loop_restarted` — пауза по `RestartPolicy` (1 с, удвоение, максимум 5 минут).

## Как работает

1. `report(marker, message, attributesProvider = { emptyMap() }, throwable)` — `try` → гейт → `emit`;
   провайдер атрибутов вызывается только после гейта (по умолчанию — общий синглтон пустой map, аллокаций нет).
2. Если `!log.isLoggable(marker.level)` — выход без работы: `attributesProvider` не вызывается, текст
   `[<id>] <message>`, `details` и `k=v` не строятся.
3. Текст `[<id>] <message>`; `sdk_version` (`BuildConfig.LIBRARY_VERSION`, задаётся в `WBAnalytics2ServiceLocator`)
   ставится последним и перекрывает одноимённый ключ вызывающего.
4. FATAL: `log.logFatal(Error(text, throwable), attributes())`, ERROR: `log.logError(...)` — атрибуты в `details`,
   причина в `cause`. У хоста без своего `logFatal` сообщение приходит в `logError` (default-делегирование).
5. WARN: `log.logWarn("<text> k=v, k=v")` — атрибуты вклеены в строку, потому что у `logWarn` нет `details`.
6. Весь блок в `try/catch (Throwable)`; сбой логгера хоста (включая `Error`) наружу не уходит — метод не suspend, `CancellationException` здесь не генерируется.
7. Реальный получатель — `WBAnalytics2LoggerImpl`: делегирует в `wbAnalytics2CustomLogger` (публичный `var`
   в `Util.kt`, self-ссылка отбрасывается `takeIf { it !== this }`), без него пишет в `android.util.Log` (тег `WBA2`).
   Стратегия: `logStrategy = customLogger?.logStrategy ?: platformLogStrategy`; каналы `Impl` без гейта — он
   в `isLoggable` и lazy-обёртках `logX { }` (п. 2 выше). Сбой канала или `logStrategy` хоста ловится здесь и уходит в logcat.
8. Сеть: `NetworkSnapshot.toDiagnosticAttributes` → `network` (транспорты через запятую или `none`), `validated` (если не `null`).

## Уровни логирования

`LogLevel` по возрастанию подробности: `OFF` < `FATAL` < `ERROR` < `WARN` < `INFO` < `DEBUG`; `priority` совпадает
с `ordinal` (0…5), `includes(other) = this != OFF && priority >= other.priority`. Уровень не сохраняется и не
сериализуется, порядок объявления — контракт для UI.

| `LogLevel` | Molly | Каналы `WBAnalytics2Logger` |
|---|---|---|
| `OFF` | — | вызова нет |
| `FATAL` | `fatal` | `logFatal` |
| `ERROR` | `error` | `logError` |
| `WARN` | `warning` | `logWarn`, `logException` |
| `INFO` | `info` | `logInfo` |
| `DEBUG` | `debug` | `logDebug`, JSON событий |

Логического уровня выше `DEBUG` нет; `logException` навсегда WARN-канал: «неожиданно, но обработано».
«Нет» — лямбда не вызывается, строка и `details` не собираются (lazy-перегрузки на каждый канал).

Без кастомного логгера порог даёт `platformLogStrategy`: `isLoggable` на каждый уровень, а `logLevel`
читается пробами по `LogLevel` `DEBUG→INFO→WARN→ERROR→FATAL`; `ASSERT` — только маппинг приоритета, иначе `OFF`:

| Условие (по порядку) | Уровень |
|---|---|
| `BuildConfig.DEBUG` (debug-bias в `isLoggableOnPlatform`) | `DEBUG` |
| `Log.isLoggable("WBA2", DEBUG)` (liblog `D`, `V`) | `DEBUG` |
| `Log.isLoggable("WBA2", INFO)` | `INFO` |
| `Log.isLoggable("WBA2", WARN)` | `WARN` |
| `Log.isLoggable("WBA2", ERROR)` | `ERROR` |
| `Log.isLoggable("WBA2", FATAL.platformPriority())` = `ASSERT` (liblog `F`) | `FATAL` |
| все пробы ложны (liblog `S`/`SUPPRESS`) | `OFF` |

Target-gate — одна проба на решение: в release `Log.isLoggable("WBA2", target)`, в debug 0 проб (сразу `true`).

`FATAL` читается через `Log.ASSERT`: константы `FATAL` в `android.util.Log` нет. Вне debug-сборки
неизвестный литерал (включая `OFF`) даёт liblog-дефолт `INFO`.

При `log.tag.WBA2=F`/`ASSERT` FATAL-строка доставляется: `WBAnalytics2LoggerImpl` пишет её через
`Log.println(Log.ASSERT, "WBA2", "FATAL <details>
<stacktrace>")` — приоритет `ASSERT (7)` проходит
порог `F`, а logcat рендерит запись меткой `F/`. Stacktrace входит в текст сообщения. `Log.wtf` не
используется: AOSP пишет его с приоритетом **ERROR (6)**, и при `log.tag.WBA2=F` такая строка была бы
отброшена платформой. Приоритет `ASSERT` даёт только `Log.println(Log.ASSERT, …)` (наш platform-путь); Molly
(`AndroidFatalLogSink`) и host-адаптер AndroidNative (его `logFatal` → Molly fatal) пишут через `Log.wtf`, а он уходит
с приоритетом `ERROR (6)`: на хостовом теге `log.tag.<tag>=ASSERT` FATAL срезается (потолок `ERROR`) — хосту нужен свой `Log.println(Log.ASSERT, …)`.

Легаси-хост с одним `isEnabled` (deprecated): `true` → безусловный `DEBUG`, то есть все уровни без сверки с
`log.tag` (поведение 1.0.x, `debugLogStrategy`), `false` → абсолютный `OFF` (`log.tag` не оживляет).

## Инварианты

- Сбой диагностики или логгера хоста не ломает доставку: `report` не пробрасывает `Throwable`
  (`DiagnosticsReporterTest.doesNotPropagateLoggerFailure`, `DiagnosticsReporterTest.doesNotPropagateLoggerError`).
- Гейт уровня (`DiagnosticsReporterTest.levelGatesMarkers`): `WARN` — FATAL/ERROR/WARN-маркеры доходят;
  `ERROR` — только FATAL/ERROR; `FATAL` — только FATAL; `OFF` — ни одного вызова.
- Уровень и id маркеров зафиксированы (`DiagnosticsReporterTest.markersHaveExpectedIdsAndLevels`).
- `sdk_version` нельзя подменить атрибутом вызывающего (`DiagnosticsReporterTest.sdkVersionAttributeIsNotOverriddenByCaller`).
- Fatal-маркер доходит до хоста, реализующего только `logError`, через default-тело `logFatal`
  (`HostLoggerCompatibilityTest.legacyHostReceivesEvictionThroughLogFatalDefaultDelegation`), и ровно один раз:
  либо в `logFatal`, либо в `logError`, но не в оба (`HostLoggerCompatibilityTest.hostImplementingLogFatalReceivesEvictionThereAndNotInLogError`).
- `wba_insert_failed` — один раз на класс исключения (`WBAnalytics2InsertFailureTest.repeatedFailureOfSameTypeIsReportedOnce`).
- Отмена scope не порождает `wba_send_loop_restarted` (`WBAnalytics2SenderServiceSupervisionTest.scopeCancellationStopsWithoutRestartOrDiagnostic`).
- Группы `wba_queue_eviction` ограничены топом и сортируются детерминированно
  (`QueueEvictionReporterTest.limitsGroupsToTopAndAggregatesTheRest`,
  `QueueEvictionReporterTest.groupsWithEqualCountAreOrderedByNameThenImportance`).

## Ловушки

- `report` ловит `Throwable`, включая `Error`: сбой логгера хоста (например `OutOfMemoryError`) не доходит
  до вызывающего. Принятый побочный эффект — глотаются и `Error` из собственного emit (OOM/LinkageError).
- `sdk_version` берётся из `BuildConfig.LIBRARY_VERSION`: сначала переменная окружения `CI_COMMIT_TAG`,
  иначе `wb.analytics.version` из `gradle.properties` (`library/build.gradle.kts`). При `includeBuild`
  в проекте хоста SDK собирается с окружением хоста: `CI_COMMIT_TAG` может оказаться тегом хоста,
  без тега — значением из `gradle.properties`, которое не обязано совпадать с проверяемой веткой.
- Маркер в logcat не виден по имени, если исключение — `UnknownHostException`: по Javadoc
  `android.util.Log.getStackTraceString` его трассу не печатает. Текст `[wba_*]` лежит в `Error.message`,
  а `WBAnalytics2LoggerImpl.logError` пишет `details.toString()` как сообщение — искать по атрибутам.
- `logLevel = OFF` кастомного логгера не перебивается `log.tag`; легаси-хост с `isEnabled = false` глушит так же.
- Что станет с маркером у хоста, определяет его реализация `WBAnalytics2Logger`: FATAL/ERROR приходят как
  `Error` с `details`, WARN — только строкой. Хост, реализовавший `logFatal`, не должен форвардить его
  в non-fatal-бакет: SDK диспатчит ровно один метод на вызов, иначе двойной счётчик потерь.
- `WBAnalytics2LoggerImpl.isEnabled` = `logStrategy.logLevel != LogLevel.OFF`: у `LevelAwareLogStrategy`
  это 0 проб, у прочих — до 6; допущение о монотонности не нужно. Хост не должен выводить `isEnabled`
  из `logStrategy`: default `logStrategy` читает `isEnabled` — рекурсия.
- `message` в `wba_send_failed` и в `wba_endpoint_fallback` разный по смыслу при одинаковых `exception`/`code`:
  первый про цикл попыток, второй про момент переключения.
- Практика (Sentry, 2026-10-16): `wba_send_failed` — почти в каждом событии с breadcrumbs; `wba_queue_eviction`
  наблюдается на фоне сетевых ошибок отправки.

## Как менять

1. Новый маркер — запись в `DiagnosticMarker` (id с префиксом `wba_`, уровень), атрибуты — константы
   в `DiagnosticAttributes`, значения из текста исключений — через `toAttributeValue`.
2. Для сложных полей — отдельный `*Reporter` в `diagnostics/` по образцу `QueueEvictionReporter`,
   регистрация в `WBAnalytics2ServiceLocator`.
3. Вызов — только через `DiagnosticsReporter.report` (атрибуты — провайдер, строится после гейта); не обращаться к `WBAnalytics2Logger` напрямую.
4. Тест на id, уровень и набор атрибутов рядом с существующими в `diagnostics/`; добавить строку в таблицу выше.
5. Не класть в атрибуты данные пользователя и тела событий: атрибуты уходят в хост-логгер и дальше в трекер.

## См. также

- [endpoint-fallback](endpoint-fallback.md) — когда срабатывает `wba_endpoint_fallback`.
- [send-loop](send-loop.md) — `SendResult.Fail`, перезапуск цикла.
- [storage-queue](storage-queue.md) — вытеснение, `removed_important`.
- [loss-investigations](../architecture/loss-investigations.md) — как читать маркеры при расследовании потерь.
- [invariants](../architecture/invariants.md) — инвариант про отказоустойчивость диагностики.

## Открыто

- [идея] Маркер `wba_send_anomaly` для смены метода или URL в ответе (`priorResponse`).
