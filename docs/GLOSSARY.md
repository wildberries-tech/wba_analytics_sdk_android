# Словарь терминов

Символы — в `library/src/main/java/ru/wildberries/`; пути даны от этого корня.

| Термин | Что это | Символ |
|---|---|---|
| important event | Событие с повышенной важностью: при переполнении очереди вытесняется после обычных. Отправляется `logImportantEvent`. | `analytics/WBAnalytics2.kt` → `WBAnalytics2.logImportantEvent`, `analytics/db/WBAnalytics2Database.kt` → `EventEntity.IMPORTANCE_HIGH` |
| common parameters | Параметры, которые SDK добавляет ко всем событиям; задаются `setCommonParameter`. | `analytics/WBAnalytics2.kt` → `WBAnalytics2.setCommonParameter` |
| required common parameters / gate | Ключи общих параметров, без которых события не обрабатываются. Gate держит обработку, пока все не присвоены, либо до таймаута; открывается один раз. | `analytics/CommonParametersGate.kt` → `CommonParametersGate` |
| enricher | Публичный хук, дописывающий поля в событие при обработке; существующие параметры не перезатирает. | `analytics/EventEnricher.kt` → `EventEnricher`, `analytics/EventEnricherRegistry.kt` → `EventEnricherRegistry` |
| батч | Пачка событий одного запроса, ограниченная числом событий и размером. | `analytics/batch/BatchData.kt` → `BatchData`, `analytics/batch/BatchingConfig.kt` → `BatchingConfig` |
| очередь (Room) | Таблица неотправленных событий в локальной БД. | `analytics/db/WBAnalytics2Database.kt` → `EventEntity` |
| eviction | Удаление самых малозначимых и старых событий, когда очередь превысила лимит `WBA2Config.maxEventsInCache`. | `analytics/event/EventsRepository.kt` → `EventsRepository.deleteOldestEventsThatExceed`, `analytics/event/EvictionResult.kt` → `EvictionResult` |
| oversized row | Событие, чьи `extras` больше допустимого размера; удаляется из очереди перед сборкой батча. | `analytics/event/EventsRepository.kt` → `EventsRepository.deleteOversizedEvents`, `analytics/db/WBAnalytics2Database.kt` → `OversizedEvent` |
| send loop | Фоновый цикл отправки: запускает текущую стратегию и перезапускает её после сбоя. | `analytics/send/WBAnalytics2SenderService.kt` → `WBAnalytics2SenderService` |
| стратегия отправки | `Immediate` шлёт сразу, пока есть сеть; `Scheduling` планирует задачу через планировщик. Выбор зависит от состояния процесса (передний план или недавний уход с него). | `analytics/send/SendStrategy.kt` → `ImmediateSendStrategy`, `analytics/send/SendStrategy.kt` → `SchedulingSendStrategy`, `analytics/send/SendStrategyProvider.kt` → `SendStrategyProvider` |
| retry policy | Политика повторов отправки одного батча; публичная. | `analytics/config/RetryPolicy.kt` → `RetryPolicy` |
| restart policy | Экспоненциальная задержка перед перезапуском упавшего send loop. | `analytics/send/RestartPolicy.kt` → `RestartPolicy` |
| `batch_num` / `event_num` | Сквозные счётчики (в коде `batchNumber` / `eventNumber`) отправленных батчей и событий, уходят на сервер в метаданных и в событиях. | `analytics/api/Models.kt` → `Meta.batchNumber`, `analytics/api/Models.kt` → `Event.eventNumber` |
| `SentInfo` | Единственная строка в БД с числом отправленных батчей и событий; источник номеров. | `analytics/db/WBAnalytics2Database.kt` → `SentInfoEntity` |
| резервный домен (fallback endpoint) | Запасной https-URL, на который хост переключается после серии недоступностей при наличии интернета. | `analytics/send/fallback/EndpointFallback.kt` → `EndpointFallback`, `analytics/send/fallback/FallbackTrigger.kt` → `FallbackTrigger` |
| `NetworkSnapshot` / validated-сеть | Снимок активной сети; `validated` — сеть прошла проверку доступа в интернет. | `analytics/network/NetworkSnapshot.kt` → `NetworkSnapshot` |
| атрибуция | Определение источника установки приложения и отправка события установки. | `attribution/api/WBAttributionTracker.kt` → `WBAttributionTracker` |
| fingerprint | Набор характеристик устройства, собираемый и передаваемый при проверке атрибуции. | `attribution/impl/fingerprint/DeviceFingerprintCollector.kt` → `DeviceFingerprintCollector` |
| автоматические события | События, которые SDK шлёт сам: `first_open`, `application_start`, `heartbeat`; включаются стратегией. | `analytics/automatic/AutomaticEventsStrategy.kt` → `AutomaticEventsStrategy`, `analytics/automatic/AutomaticEventsTracker.kt` → `AutomaticEventsTrackerImpl` |
| диагностический маркер | Идентификатор `wba_*` диагностического события SDK о собственном сбое. | `analytics/diagnostics/DiagnosticMarker.kt` → `DiagnosticMarker` |
