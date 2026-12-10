---
title: Потоки и корутины
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/
  - library/src/main/java/ru/wildberries/pub/WBAnalytics2/
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/
verified: 2f4df5b 2026-10-22
---

# Потоки и корутины

TL;DR: вся фоновая работа SDK идёт в scope'ах из `CoroutineScopeFactory` (`SupervisorJob` +
`Dispatchers.Default`). `logEvent` не блокирует вызывающий поток: событие кладётся в unbounded-канал,
а запись в Room делает consumer-корутина. Отправка батчей сериализована мьютексом внутри процесса.

## Где в коде

- `CoroutineScopeFactory.kt` → `CoroutineScopeFactoryImpl.create`
- `WBAnalytics2Impl.kt` → `WBAnalytics2Impl.channel`
- `WBAnalytics2Impl.kt` → `WBAnalytics2Impl.enqueueEvent`
- `WBAnalytics2Impl.kt` → `WBAnalytics2Impl.commonParameters`
- `util/ProcessForegroundData.kt` → `ProcessForegroundDataProvider.processForegroundData`
- `send/SendAllAnalyticEventsOperation.kt` → `SendAllAnalyticEventsOperation.sendBatchLock`
- `send/SendAllEventsOperationJobService.kt` → `SendAllEventsOperationJobService.onStartJob`
- `WBAnalytics2ServiceLocator.kt` → `WBAnalytics2ServiceLocator.get`
- `WBAnalytics2ServiceLocator.kt` → `WBAnalytics2ServiceLocator.Companion.getInstance`
- `FeatureInitializer.kt` → `FeatureInitializer.create`

## Как работает

1. `CoroutineScopeFactoryImpl.create` отдаёт новый scope на каждый вызов: `SupervisorJob`, `CoroutineName`,
   `Dispatchers.Default`. Сбой одной дочерней корутины не отменяет остальные.
2. Scope'ы получают `WBAnalytics2Impl`, `WBAnalytics2SenderService`, `SendAllEventsOperationJobService`,
   `AdIdProvider`, `ProcessForegroundDataProvider`, `SessionProviderImpl`, `AttributionStrategy`.
3. `logEvent` / `logImportantEvent` вызывают `enqueueEvent`: проверка имени, `isCollectionEnabled`,
   `Channel.trySend` в `WBAnalytics2Impl.channel` (`Channel.UNLIMITED`, не блокирует и не теряет событие).
4. Consumer канала — `consumeAsFlow().onEach(...).launchIn(myScope)` в `init` `WBAnalytics2Impl`.
   Он ждёт `CommonParametersGate.await`, затем по одному обогащает событие, проверяет размер и вызывает
   `EventsRepository.add`. Один consumer на экземпляр — события одного экземпляра пишутся по порядку.
5. Room: DAO — suspend-функции; база строится с `setQueryCoroutineContext(Dispatchers.IO.limitedParallelism(4))`
   (`buildInstance`). `BatchRepositoryImpl.getBatch` и чтение атрибуции (`AttributionDataSourceImpl`)
   дополнительно переключаются на `Dispatchers.IO`, `AdIdProvider` — запрашивает id на `Dispatchers.IO`.
6. Чтение очереди событий выполняется через suspend-функцию `EventsRepository.useEventsSequence` с прямым обходом SQLiteStatement; вставка через `AnalyticsEventsDao.add` со списком выполняется в контексте вызывающей корутины.
7. `ProcessForegroundDataProvider.processForegroundData` — единственное место, слушающее
   `ProcessLifecycleOwner`. Это `StateFlow` с `SharingStarted.WhileSubscribed(5000)`; подписчики:
   `SessionProviderImpl`, `SendStrategyProvider`, `AutomaticEventsTrackerImpl`.
8. `SendAllAnalyticEventsOperation.sendBatch` берёт `sendBatchLock` (`kotlinx.coroutines.sync.Mutex`) на чтение,
   отправку и удаление батча. Тот же экземпляр операции использует `ImmediateSendStrategy` и
   `SendAllEventsOperationJobService`, поэтому они не отправляют параллельно.
9. `FeatureInitializer.create` инициализирует граф зависимостей в `GlobalScope` на `Dispatchers.Default`,
   чтобы не нагружать main.

### Что потокобезопасно в публичном API

Изменяемые структуры публичного API — lock-free, кроме сервис-локатора:

- `WBAnalytics2Impl.commonParameters` — `AtomicReference` с persistent map; `setCommonParameter(s)`.
- `CustomHeadersRepositoryImpl` — `AtomicReference<Headers>`; `setCustomHeader(s)`.
- `EventEnricherRegistryImpl` — `AtomicReference` с persistent list; `addEventEnricher`.
- `WBAnalytics2Impl.isCollectionEnabled` — `@Volatile`.
- `logEvent` / `logImportantEvent` — `Channel.trySend`.
- `WBAnalytics2ServiceLocator.get` — `synchronized(map)`.

## Инварианты

- `logEvent` не выполняет запись в БД и не ждёт: он только `trySend` в unbounded-канал
  (косвенно `WBAnalytics2InsertFailureTest`: consumer переживает сбои вставки).
- Одновременно идёт не более одной отправки батча на процесс: `sendBatchLock`
  (тест отсутствует).
- `reportedOversizedEvents` и `reportedInsertFailures` — обычные `mutableSetOf`; безопасны, только пока
  их трогает единственный consumer (тест отсутствует).
- Конкурентные `append` enrichers не теряются (`EventEnricherRegistryImplTest`, тест `concurrent append keeps every registered enricher`).
- Конкурентные `setCustomHeader` и `setCommonParameter` не теряют ключи (тест отсутствует).

## Ловушки

- Мьютекс отправки внутрипроцессный. Другой процесс приложения с этим SDK имеет свою `sendBatchLock`
  и своё соединение с той же БД.
- Unbounded-канал не ограничивает память: при долгом ожидании `CommonParametersGate.await`
  (до `REQUIRED_COMMON_PARAMETERS_TIMEOUT`) события копятся в канале.
- `GlobalScope` в `FeatureInitializer` не отменяется; он нужен только на старте.
- Провайдеры в `buildInstance` выполняются под `synchronized(map)`; тяжёлая работа в провайдере блокирует
  все остальные `get`.
- В тестах `CoroutineScopeFactory` подменяется на `TestScope` (например `WBAnalytics2InsertFailureTest`).

## Как менять

1. Новый scope — только `CoroutineScopeFactory.create("Имя")`, имя попадает в `CoroutineName`.
2. Не вызывать блокирующий Room-код из `logEvent`: оставлять запись в consumer.
3. Новый общий изменяемый стейт — `AtomicReference` с persistent-структурой либо `Mutex` в
   singleton-классе локатора.

## См. также

- [Обзор SDK](overview.md)
- [Словарь](../GLOSSARY.md)
