---
title: Гарантии доставки
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/send/
  - library/src/main/java/ru/wildberries/pub/analytics/batch/
  - library/src/main/java/ru/wildberries/pub/analytics/db/
  - library/src/main/java/ru/wildberries/pub/analytics/device/MetadataCollector.kt
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/send/
  - library/src/test/java/ru/wildberries/pub/analytics/EventDeliveryEndToEndTest.kt
verified: ef28d55 2026-11-02
---

# Гарантии доставки

TL;DR: SDK не гарантирует доставку: событие, записанное в Room, удаляется только после 200 или по правилу потери;
до записи и по правилам потери оно теряется, а 200 не значит «сохранено». Номера
`batch_num` / `event_num` тратятся только на 200, поэтому потери до отправки дыр не дают, а
повтор уже принятого сервером батча даёт дубль с тем же номером. Журнал разобранных случаев —
[loss-investigations.md](loss-investigations.md). Пути ниже — от `library/src/main/java/ru/wildberries/pub/analytics/`.

## Где в коде

- `send/SendAllAnalyticEventsOperation.kt` → `SendAllAnalyticEventsOperation.execute`
- `send/SendAllAnalyticEventsOperation.kt` → `SendAllAnalyticEventsOperation.sendBatch`
- `send/SendAllAnalyticEventsOperation.kt` → `SendAllAnalyticEventsOperation.sendBatchLock`
- `send/SendAllAnalyticEventsOperation.kt` → `HttpStatusException`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.getBatch`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.fulfillBatch`
- `batch/BatchRepositoryImpl.kt` → `BatchRepositoryImpl.batchSent`
- `db/WBAnalytics2Database.kt` → `SentInfoEntity.incrementSentInfo`
- `db/WBAnalytics2Database.kt` → `AnalyticsEventsDao.getFirstApiData`
- `device/MetadataCollector.kt` → `MetadataCollector.collect`

## Что значит «доставлено»

- Успех — код ответа ровно 200 от `Transport.send`. Любой другой код превращается в
  `HttpStatusException(code)` и обрабатывается как ошибка: повтор по `RetryPolicy` или `SEND_FAILED`.
- `HttpTransport` закрывает ответ, не читая тело: содержимое ответа сервера на решение не влияет.
- Сервер не валидирует запрос: 200 приходит и на тело `not json`, на пустое тело, на мусорный
  `X-Api-Key` (эксперимент, 2026-10). 200 ≠ «сохранено»; решение доверять 200 —
  [ADR 0007](../decisions/0007-server-trust-boundary.md).
- После 200 `batchSent` в одной транзакции удаляет события батча и увеличивает счётчики.
- События уходят из очереди без 200 только по правилам потери: oversized-строка при чтении батча,
  eviction, `OutOfMemoryError` при отправке (`dropBatch`). Полный список — чек-лист в
  [event-lifecycle.md](event-lifecycle.md#чек-лист-почему-событие-могло-не-дойти).

## Нумерация

- `SentInfoEntity` — одна строка на БД (`id = 0`): `batchesSent`, `eventsSent`. БД одна на процесс
  ([overview.md](overview.md#несколько-экземпляров)), строка общая для всех `apiKey` и `apiUrl`
  ([ADR 0006](../decisions/0006-shared-sent-info.md)).
- `fulfillBatch` назначает `batch_num = batchesSent + 1` и `event_num` подряд от `eventsSent + 1`
  в порядке событий батча. Счётчики не меняются (кроме создания нулевой строки `SentInfoEntity` в `getSentInfo`): номер — проекция счётчика на момент сборки.
- Счётчики растут только в `batchSent` (`incrementSentInfo`: +1 батч, +число событий) после 200.
- Батч собирается по паре `apiKey` + `apiUrl` первого события очереди (`getFirstApiData`, порядок
  `importance DESC, id ASC` по всем ключам). Следующий номер получает тот ключ, чьё событие стоит первым.
- Сборка, отправка и `batchSent` идут под одним `sendBatchLock`: два цикла отправки (стратегия и
  `SendAllEventsOperationJobService`) делят один экземпляр операции и не соберут номер дважды параллельно.

Тесты: `SendAllAnalyticEventsOperationCounterTests`, `EventDeliveryEndToEndTest`
(`failedSendKeepsEventsAndDeliversThemLaterWithoutNumberingGaps`,
`allEventsAreDeliveredInImportanceOrderWithContinuousNumbering`).

## Повторы и дубли

Повторы двух уровней:

1. **Внутри цикла** (`sendBatch` с `BatchData`): все попытки отправляют **один и тот же** объект батча —
   тот же `local_time`, тот же `batch_num`, те же события и `event_num`. Между попытками —
   `RetryPolicy.nextDelay(attempt)`; при переключении на резервный URL (`EndpointRoute.onFailure`)
   следующая попытка идёт сразу, тем же объектом, на другой хост. Число попыток не передаётся
   ни в теле, ни в заголовках (заголовки — пользовательские + `X-Api-Key`).
   Тест: `given fallback down for a whole cycle, when next cycle delivers, then the batch is not renumbered`
   (у всех отправок одного номера одни `event_num` и один ключ); общий `local_time` копий (тест отсутствует).
2. **Между циклами**: попытки исчерпаны → `SendResult.Fail`, диагностика `wba_send_failed`, eviction.
   Затем `execute` (tailrec) заново берёт `ApiData` головы очереди (`getFirstApiData`), ждёт `delayBetweenBatches` (2 с в `WBA2Config.Default`) и вызывает
   `sendBatch`, который **собирает батч заново** из головы очереди: новый `local_time`
   (`MetadataCollector.collect` при каждой сборке), номера прежние (счётчик не вырос). Предела числа
   циклов нет: пока в очереди есть события, цикл продолжается. Тесты: `batchWith429IsKeptAndSentOnNextAttempt`,
   `singleEventWith429AfterRetriesIsKeptAndSentOnNextAttempt`.

Голова очереди между циклами может смениться: пришли important-события, eviction удалил часть строк,
первым стал другой `apiKey`. Тогда тот же `batch_num` достаётся другому набору событий или другому
ключу. (тест отсутствует)

Откуда дубли (одинаковый `batch_num` у сервера):

- Сервер принял тело и ответил 200, а клиент ответа не получил (таймаут чтения, обрыв, отмена
  корутины) — повтор внутри цикла или в следующем. Основной разобранный случай — короткий
  `readTimeout`; см. [ADR 0008](../decisions/0008-read-timeout.md) и [transport.md](../subsystems/transport.md).
- 200 получен, но транзакция `batchSent` не завершилась (процесс убит, исключение БД) — события
  и счётчик остались, следующий цикл шлёт те же номера.
- Основной и резервный хост: копии одного номера могут прийти на оба.

SDK не дедуплицирует: идентификатор попытки не передаётся, сервер не может отличить повтор от нового.

## Дыры

Номер тратится только на 200, поэтому:

- Потери до отправки (лимит размера, сбой вставки, oversized при чтении, eviction, `dropBatch`)
  дыр **не** дают: номера считаются от счётчика при следующей сборке. Тест:
  `EventDeliveryEndToEndTest.overflowEvictsOldestNormalEventsAndDeliversImportantOnes`.
- Дыра в номерах одного `apiKey` — обычно номер ушёл другому ключу того же устройства (общий счётчик).
  Сначала собрать номера по **всем** ключам устройства.
- Дыра в объединении всех ключей — SDK получил 200, а батч не сохранён: проблема на стороне приёма
  (сервер, прокси, редирект). Пример — инцидент 256 КиБ в [ADR 0007](../decisions/0007-server-trust-boundary.md).

## Ловушки

- `fallbackToDestructiveMigration(true)` в `WBAnalytics2ServiceLocator`: при отсутствии миграции
  БД пересоздаётся — очередь потеряна, `SentInfo` с нуля, номера начинаются с 1 повторно.
- SDK не задаёт `allowBackup` и правил исключения: Auto Backup приложения-хоста может восстановить
  файл БД с прежним `SentInfo` и очередью — повтор номеров и событий.
- `local_time` — время сборки батча, а не события и не попытки: копии внутри цикла его не различают.
- Таймауты HTTP влияют на дубли: явное `HttpTimeouts()` даёт другой `readTimeout`, чем `HttpTransport()`
  без аргументов ([transport.md](../subsystems/transport.md)).

## Как менять

- Новый путь удаления событий — без изменения счётчиков, иначе появятся ложные дыры; добавить строку в
  чек-лист [event-lifecycle.md](event-lifecycle.md) и маркер диагностики.
- Изменение момента инкремента счётчика — только в транзакции с удалением событий
  ([invariants.md](invariants.md#отправка-и-нумерация)); проверить `SendAllAnalyticEventsOperationCounterTests`.
- Новое разобранное расследование — строкой в [loss-investigations.md](loss-investigations.md), не сюда.

## См. также

- [Путь события](event-lifecycle.md)
- [Инварианты](invariants.md)
- [Журнал расследований](loss-investigations.md)
- [ADR 0006: общий SentInfo](../decisions/0006-shared-sent-info.md)
- [ADR 0007: граница доверия к серверу](../decisions/0007-server-trust-boundary.md)

## Открыто

- [ожидает] Лимит батча 200 КБ, `followRedirects(false)`, проверка дописанности тела запроса
  (ANDR-113218, патч не в git).
- [идея] Заголовок-подтверждение от сервера: принимать как успех только 200 с подтверждением сохранения.
- [идея] Сервер отвечает 413 на слишком большое тело вместо 200.
- [идея] Дедупликация на бэке по `device_id` + `batch_num`.
- [идея] gzip тела: бэк не поддерживает; JSON батча сжимается примерно в 8 раз.
