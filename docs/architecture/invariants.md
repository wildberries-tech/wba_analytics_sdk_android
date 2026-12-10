---
title: Инварианты SDK
verified: 8a39961 2026-10-22
---

# Инварианты SDK

TL;DR: правила, которые нельзя ломать правкой кода. Перечислены только подтверждённые в коде; у каждого
символ и тест. Путь события по шагам — [event-lifecycle.md](event-lifecycle.md). Пути тестов даны от
`library/src/test/java/ru/wildberries/pub/analytics/`.

## Приём и подготовка события

- Имя события — 1..`MAX_EVENT_NAME_LENGTH` символов, иначе `IllegalArgumentException`; проверка идёт раньше
  проверки `isCollectionEnabled`. Ключ общего параметра — 1..`MAX_COMMON_PARAMETER_KEY_LENGTH`.
  Символ: `WBAnalytics2Impl.enqueueEvent`, `WBAnalytics2Impl.setCommonParameter`. (тест отсутствует)
- При `isCollectionEnabled == false` событие в канал не попадает. Символ: `WBAnalytics2Impl.enqueueEvent`.
  (тест отсутствует)
- Явные параметры события приоритетнее общих; общие, появившиеся после `logEvent`, дописываются только в
  отсутствующие ключи. Символы: `WBAnalytics2Impl.mergeParameters`, `WBAnalytics2Impl.fillMissingCommonParameters`.
  Тест: `WBAnalytics2RequiredCommonParametersTest` (сценарии When «an event carries its own value for a required key» и
  «a common parameter changes between logEvent and processing»).
- Gate открывается один раз и навсегда: последующее удаление ключа его не закрывает. Присвоение `null`
  считается присвоением. По таймауту gate открывается принудительно. Символ: `CommonParametersGate`.
  Тест: `WBAnalytics2RequiredCommonParametersTest`, сценарии When «a required parameter is explicitly set to null»,
  «the gate is already open and a required key is removed», «required parameters are never set and the timeout passes».
- Enricher не перезаписывает существующий параметр; при коллизии побеждает первый зарегистрированный;
  исключение enricher не ломает остальных. Символ: `EventEnricherRegistryImpl.enrich`.
  Тест: `EventEnricherRegistryImplTest`.
- Событие с extras больше `MAX_EVENT_EXTRAS_SIZE_IN_BYTES` не сохраняется; ровно на лимите — сохраняется.
  Размер считается после обогащения. Символ: `WBAnalytics2Impl.init`.
  Тест: `WBAnalytics2EventSizeLimitTest`.
- Сбой вставки в Room не останавливает consumer; отчёт `INSERT_FAILED` — один на тип исключения;
  отмена scope не считается сбоем. Символ: `WBAnalytics2Impl.reportInsertFailed`.
  Тест: `WBAnalytics2InsertFailureTest`.

## Очередь и eviction

- Чтение отдаёт важные события первыми (`importance DESC, id ASC`), eviction удаляет в обратном порядке
  (`importance ASC, id ASC`): important вытесняются последними, и только когда обычных не осталось.
  Символы: `EventsRepository.useEventsSequence`, `AnalyticsEventsDao.deleteEvents`,
  `AnalyticsEventsDao.getEvictionCandidates`. Тесты: `event/EventsRepositoryEvictionTest`,
  `EventDeliveryEndToEndTest`.
- Eviction запускается после каждого обработанного батча — и после успеха, и после неуспешной отправки,
  и после критического сбоя; не раньше первого батча. Символ: `SendAllAnalyticEventsOperation.sendBatch`.
  Тесты: `send/SendAllAnalyticEventsOperationTests` (`evictsExceedingEventsAfterFailedBatchAndReportsResult`,
  `eventsDeliveredInTheSameRunAreNotEvicted`, `failedSendBatchOperation` — `OutOfMemoryError` из транспорта:
  `dropBatch`, затем `deleteOldestEventsThatExceed`).
- Если чтение батча упало, oversized-строки удаляются и чтение повторяется; если oversized нет —
  исходная ошибка пробрасывается. Символ: `BatchRepositoryImpl.getBatch`.
  Тест: `data/BatchRepositoryImplTests`.

## Отправка и нумерация

- Успех отправки — код ровно 200; любой другой код — `HttpStatusException` и повтор или неуспех.
  Символ: `SendAllAnalyticEventsOperation.sendBatch`. Тесты: `send/SendAllAnalyticEventsOperationTests`
  (`batchWith429IsKeptAndSentOnNextAttempt`, `serverErrorKeepsSingleEventAndSendsItOnNextAttempt`).
- События удаляются и счётчики `batch_num` / `event_num` растут только в `batchSent`, в одной транзакции;
  неуспех их не трогает. Символы: `BatchRepositoryImpl.batchSent`, `SentInfoEntity.incrementSentInfo`.
  Тесты: `send/SendAllAnalyticEventsOperationCounterTests` (`given server error responses on fallback, when delivered later, then counters advance only on success`),
  `EventDeliveryEndToEndTest.failedSendKeepsEventsAndDeliversThemLaterWithoutNumberingGaps`.
- Номера батча и событий считаются от `SentInfoEntity` при сборке батча, поэтому eviction не создаёт дыр;
  повторная отправка того же батча не перенумеровывается. Символ: `BatchRepositoryImpl.fulfillBatch`.
  Тесты: `EventDeliveryEndToEndTest.overflowEvictsOldestNormalEventsAndDeliversImportantOnes`,
  `send/SendAllAnalyticEventsOperationCounterTests` (`given fallback down for a whole cycle, when next cycle delivers, then the batch is not renumbered`).
  Для oversized-строк и `dropBatch` по структуре кода счётчики не меняются (тест отсутствует).
- Очередь общая для всех `apiKey`: следующий батч берёт `ApiData` первого по порядку чтения события,
  а в батч попадают события только этой пары `apiKey` + `apiUrl`. Символы: `AnalyticsEventsDao.getFirstApiData`,
  `EventsRepositoryImpl.getEventsSequence`. (тест отсутствует)
- Критический сбой отправки (`OutOfMemoryError`) удаляет только события этого батча. Символ:
  `BatchRepository.dropBatch`. Тест: `EventDeliveryEndToEndTest.criticalFailureDropsOnlyFailedBatch`.

## Резервный endpoint и диагностика

- Резервный URL не включается на коды ответа < 500 и без validated-сети; серию неудач подряд сбрасывает ошибка, не считающаяся
  недоступностью, или отсутствие интернета на момент ошибки. Символы: `FallbackTrigger.onFailure`, `NetworkSnapshot.hasInternet`.
  Тест: `send/fallback/FallbackTriggerTest`.
- `register(key, null)` и пустой URL не сбрасывают уже зарегистрированный резервный URL ключа;
  невалидный или не-https URL отклоняется. Символ: `EndpointFallback.register`.
  Тест: `send/fallback/EndpointFallbackTest`.
- Сбой диагностического маркера не ломает отправку: отправка маркера переключения обёрнута в
  `runCatching`, а `DiagnosticsReporter.report` глотает исключения. Символы: `EndpointRoute.onFailure`, `DiagnosticsReporter.report`.
  Тесты: `send/SendAllAnalyticEventsOperationCounterTests` (`given broken marker reporting, when primary is unreachable, then the batch is delivered once to fallback`),
  `diagnostics/DiagnosticsReporterTest.doesNotPropagateLoggerFailure`.

## Модели

- Вся сериализация SDK идёт через `Json` по умолчанию (`encodeDefaults` в `main` нигде не включён), поэтому поле,
  равное значению по умолчанию, не попадает в JSON, если оно не помечено `@EncodeDefault`. Помечено только
  `WBAnalytics2Product.price`: он пишется и при нуле. Тест: `WBAnalytics2ProductTest`
  («GIVEN price is default ZERO WHEN serialize THEN json contains price with 0 string»). Поля `quantity` и
  `inListIndex` (по умолчанию 0, без аннотации) при значении по умолчанию в JSON отсутствуют.
  (тест отсутствует)

## См. также

- [Путь события](event-lifecycle.md)
- [Потоки и корутины](threading.md) — инварианты многопоточности
- [Обзор SDK](overview.md) — инварианты жизненного цикла и сервис-локатора
