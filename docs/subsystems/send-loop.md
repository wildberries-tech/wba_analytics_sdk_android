---
title: Send loop
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/send/
  - library/src/main/java/ru/wildberries/pub/analytics/config/RetryPolicy.kt
  - library/src/main/java/ru/wildberries/pub/analytics/config/SendingDelays.kt
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/send/
verified: 2f4df5b 2026-10-22
---

# Send loop

TL;DR: `WBAnalytics2SenderService` при старте процесса запускает цикл отправки. Стратегия зависит от
жизненного цикла процесса: на переднем плане `ImmediateSendStrategy` шлёт сама, в фоне
`SchedulingSendStrategy` планирует системный джоб, который вызывает ту же `SendAllAnalyticEventsOperation`.
Операция берёт голову очереди, собирает батч, повторяет отправку по `RetryPolicy` и после неуспеха
не выходит, а ждёт и пробует снова. Упавший цикл перезапускает `RestartPolicy`.
Что значит «доставлено», нумерация и дубли — [delivery-guarantees.md](../architecture/delivery-guarantees.md).

## Где в коде

Пути — от `library/src/main/java/ru/wildberries/pub/analytics/`.

- `send/WBAnalytics2SenderService.kt` → `WBAnalytics2SenderService`
- `send/WBAnalytics2SenderService.kt` → `WBAnalytics2SenderService.invokeStrategy`
- `send/RestartPolicy.kt` → `RestartPolicy.delayFor`
- `send/SendStrategyProvider.kt` → `SendStrategyProvider.strategy`
- `send/SendStrategyProvider.kt` → `SendStrategyProvider.isImmediateSendingAvailableFlow`
- `send/SendStrategy.kt` → `ImmediateSendStrategy`
- `send/SendStrategy.kt` → `ImmediateSendStrategy.errorDelay`
- `send/SendStrategy.kt` → `SchedulingSendStrategy`
- `send/SendOperationScheduler.kt` → `SendOperationScheduler.schedule`
- `send/SendOperationScheduler.kt` → `SendOperationScheduler.cancel`
- `send/SendAllEventsOperationJobService.kt` → `SendAllEventsOperationJobService.onStartJob`
- `send/SendAllEventsOperationJobService.kt` → `SendAllEventsOperationJobService.onStopJob`
- `send/SendAllAnalyticEventsOperation.kt` → `SendAllAnalyticEventsOperation.execute`
- `send/SendAllAnalyticEventsOperation.kt` → `SendAllAnalyticEventsOperation.sendBatch`
- `send/SendAllAnalyticEventsOperation.kt` → `SendAllAnalyticEventsOperation.sendBatchLock`
- `config/RetryPolicy.kt` → `RetryPolicy.Exponential`
- `config/SendingDelays.kt` → `SendingDelays`

## Как работает

1. `FeatureInitializer` (AndroidX Startup) на `Dispatchers.Default` запрашивает у `WBAnalytics2ServiceLocator`
   `WBAnalytics2SenderService`; его `init` и есть старт цикла. Scope — из `CoroutineScopeFactory`
   ([threading.md](../architecture/threading.md)).
2. Конфиг: на каждый `ConfigRepository.config` (`flatMapLatest`) ждём `SendingDelays.initialDelay`, затем
   подписываемся на `SendStrategyProvider.strategy`; `mapLatest` отменяет прежнюю стратегию при смене.
3. Выбор стратегии по `ProcessForegroundData`: на переднем плане — immediate; ушли в фон с переднего плана —
   прежняя immediate, пока сеть не пропадёт; после первой потери — scheduling до возврата на передний план, даже если
   сеть вернулась; фон с холодного старта — scheduling.
4. `ImmediateSendStrategy`: по каждому появлению сети (`availabilityFlow.filter { it }`, `collectLatest`); потеря сети
   цикл не останавливает — попытки падают, каждый цикл даёт `wba_send_failed`. Цикл
   `awaitFirstApiData` → `SendAllAnalyticEventsOperation.execute` → пауза `delayBetweenOperations`. Исключение
   из `execute` (например, чтение БД) не роняет стратегию: пауза `errorDelay` растёт вдвое от
   `delayBetweenOperations` (минимум 1 с) до 5 мин, сбрасывается после успешного прохода.
5. `SchedulingSendStrategy`: следит за `EventsRepository.hasEventsFlow` (он `distinctUntilChanged`). Есть
   события — `SendOperationScheduler.schedule` (no-op, если джоб уже ждёт), нет — пауза
   `delayBetweenOperations`. При завершении стратегии `cancel` снимает джоб.
6. Джоб `SendAllEventsOperationJobService.onStartJob` создаёт новый scope и вызывает
   `execute()` без аргументов: конфиг берётся из `ConfigRepository`, пустая очередь — выход.
   Успех — `jobFinished(false)`, исключение или `Error` — `jobFinished(true)` (системный перезапуск).
7. `execute(apiData, config)` (tailrec): `sendBatch` → снова читает голову очереди
   (`getFirstEventApiDataOrNull`, ключи не различаются) → если есть, ждёт `delayBetweenBatches` и повторяет;
   пусто — выход.
8. `sendBatch` целиком под `sendBatchLock`: сборка батча (`BatchRepository.getBatch`), выбор маршрута
   (`EndpointRouter.routeFor`, см. [endpoint-fallback.md](endpoint-fallback.md)), отправка с повторами,
   обработка итога.
9. Повторы внутри цикла: исключение или код не 200 → `RetryPolicy.shouldRetry` / `nextDelay`; все попытки
   шлют один и тот же батч. `RetryPolicy.Exponential`: пауза `base^attempt + additional` секунд, попыток
   `attempts` (в `WBA2Config.Default` 10, base 1.5, additional 2.5).
10. Итог батча: `Success` → `batchSent`; `CriticalFail` (`OutOfMemoryError`) → `dropBatch`, события потеряны;
    `Fail` → события остаются, диагностика `SEND_FAILED`.
11. Eviction `deleteOldestEventsThatExceed(maxEventsInCache)` вызывается после любой из трёх веток, в том же
    `sendBatchLock`; результат уходит в `QueueEvictionReporter`.
12. После `Fail` цикл не прерывается и паузу не наращивает: `execute` заново читает голову очереди, ждёт
    `delayBetweenBatches`, `sendBatch` собирает батч заново (новый `local_time`, прежние номера — см.
    [delivery-guarantees.md](../architecture/delivery-guarantees.md#повторы-и-дубли)). Выход из цикла после
    `Fail` остановил бы отправку: `hasEventsFlow` не меняет значение при непустой очереди, и
    `SchedulingSendStrategy` не перепланировал бы джоб.
13. Перезапуск: необработанное исключение или `Error` из стратегии попадает в `retryWhen` сервиса (ловит
    `Throwable`): диагностика `SEND_LOOP_RESTARTED`, пауза `RestartPolicy.delayFor(attempt)` (1 с, удвоение,
    потолок 5 мин), цикл начинается заново с `initialDelay`.

## Инварианты

- Не более одной отправки батча на процесс: `sendBatchLock` общий у immediate и джоба
  ([threading.md](../architecture/threading.md)). Тест отсутствует.
- Смена стратегии не считается сбоем: нет `SEND_LOOP_RESTARTED`, отмена scope останавливает цикл без
  перезапуска (`strategySwitchIsNotReportedAsRestart`, `scopeCancellationStopsWithoutRestartOrDiagnostic`).
  `CancellationException` из чужого источника внутри стратегии — сбой и перезапуск
  (`foreignCancellationExceptionRestartsStrategy`).
- Постоянная ошибка не крутит горячий цикл: `permanentFailureDoesNotSpinInHotLoop` (immediate и
  перезапуск), `zeroDelayConfigStillBacksOffOnFailure`.
- Пауза перезапуска ограничена и растёт степенью двойки: `RestartPolicyTest`.
- Неуспешный батч остаётся в очереди и уходит позже: `batchWith429IsKeptAndSentOnNextAttempt`,
  `serverErrorKeepsSingleEventAndSendsItOnNextAttempt`, `transportExceptionKeepsEventsAndSendsThemOnNextAttempt`.
- `OutOfMemoryError` на отправке — единственный путь `dropBatch`, счётчики не растут: `failedSendBatchOperation`; счётчики — по структуре кода (тест отсутствует).
- Eviction идёт после каждой ветки, не трогает события, доставленные в этом же запуске:
  `evictsExceedingEventsAfterFailedBatchAndReportsResult`, `eventsDeliveredInTheSameRunAreNotEvicted`;
  сбой eviction не теряет и не дублирует отправленный батч: `evictionFailureIsPropagatedWithoutLosingOrDuplicatingSentBatch`.
- Выбор стратегии: `provideImmediateStrategyOnForeground`, `awaitNetBlockingBeforeSchedulingWhenMovedToBackground`,
  `provideSchedulingStrategyIfBackgroundOnly`. `SchedulingSendStrategy`, `SendOperationScheduler` и джоб без
  тестов.

## Ловушки

- **Head-of-line.** Голова очереди — первое событие в порядке `importance DESC, id ASC` среди всех `apiKey`
  (`AnalyticsEventsDao.getFirstApiData`), `sendBatchLock` держится на
  все попытки и паузы между ними. Один недоступный или медленный батч задерживает остальные ключи; худший
  батч держит замок около 10 минут (см. следующий пункт).
- **Лимит джоба.** Системный `JobScheduler` ограничивает работу джоба примерно 10 минутами (поведение ОС, в
  коде не проверяется). Худший цикл одного батча: `10 × readTimeout` (45 с, `HttpTransport`) плюс паузы
  `RetryPolicy` ≈ 135 с, то есть около 9,75 мин; запаса почти нет. Оценка учитывает только `readTimeout`: `connectTimeout` 40 с и
  `writeTimeout` на попытку не учтены, `callTimeout` нет, переключение на резерв на последней попытке даёт ещё одну —
  реальный худший цикл может превысить 10 мин.
- **`onStopJob` не отменяет корутину** и возвращает `true` (перепланировать). После остановки по лимиту
  старый цикл продолжает работать, а новый `onStartJob` запускает второй: два цикла идут одновременно,
  отправки по-прежнему сериализованы `sendBatchLock`. Тест отсутствует.
- **Джоб без дедлайна и без `setPersisted`.** `schedule` строит `JobInfo` только с
  `NETWORK_TYPE_NOT_ROAMING`, а при ожидающем джобе ничего не делает. Система вправе откладывать его
  сколь угодно долго; ребут планирование теряет. Контекст — [ADR 0004](../decisions/0004-huawei-background.md).
- **Рестарт обнуляет прогресс ожидания.** После `SEND_LOOP_RESTARTED` цикл ждёт `initialDelay` заново.
- **Конфиг:** комментарий в `WBA2Config.Default` называет паузы между попытками «4–60 с, всего ~115 с», но
  формула `RetryPolicy.Exponential.nextDelay` даёт 4–41 с и ≈135 с; верить формуле.
- **Повтор без разбора кода.** `RetryPolicy.shouldRetry` не смотрит на ошибку: 4xx (кроме 408/429)
  повторяется так же, как 5xx, а между циклами — без предела.

## Как менять

1. Любая правка отправки — через `SendAllAnalyticEventsOperation`: непосредственные и фоновые пути должны
   идти через общий `sendBatchLock`.
2. Новая ветка итога батча — не забыть eviction и `SEND_FAILED`/маркер; прогнать `SendAllAnalyticEventsOperation*Tests`.
3. Менять `readTimeout`, `RetryPolicy` или число попыток — пересчитать худший цикл против лимита джоба.
4. Новая стратегия — через `SendStrategyProvider`, с отменой ресурсов в `onCompletion`, как `cancel` у scheduling.
5. Не оборачивать `CancellationException` в обычные ошибки вне `invokeStrategy`.

## См. также

- [event-lifecycle.md](../architecture/event-lifecycle.md) — путь события до очереди и после неё.
- [delivery-guarantees.md](../architecture/delivery-guarantees.md) — нумерация, дубли, дыры.
- [invariants.md](../architecture/invariants.md) — общий список правил.
- [threading.md](../architecture/threading.md) — scope'ы и мьютекс отправки.
- [ADR 0004](../decisions/0004-huawei-background.md) — почему фоновая отправка на JobScheduler без дедлайна.
- [endpoint-fallback.md](endpoint-fallback.md) — `send/fallback`, `EndpointRouter`; [transport.md](transport.md) — `Transport`, таймауты.

## Открыто

- [ожидает] Очистка очереди (eviction) при старте immediate-стратегии (`772197e`, ветка `bugfix/ANDR-111607_startup_eviction`, не в master).
- [ожидает] Дедлайн фонового джоба `SendingDelays.backgroundSendDeadline` через `setOverrideDeadline`
  (локальный патч, не в master; см. [ADR 0004](../decisions/0004-huawei-background.md)).
- [идея] Отмена scope в `onStopJob`; нужна, если `readTimeout` поднимут выше ~48 с.
- [идея] Учитывать код ответа в `RetryPolicy`: 4xx (кроме 408/429), например 413, повторяются без конца.
