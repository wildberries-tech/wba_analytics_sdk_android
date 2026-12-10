---
title: Transport
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/transport/
  - library/src/main/java/ru/wildberries/pub/analytics/api/JsonBody.kt
  - library/src/main/java/ru/wildberries/pub/attribution/impl/data/AttributionDataSourceImpl.kt
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/transport/
verified: 2f4df5b 2026-10-22
---

# Transport

TL;DR: один POST на батч через OkHttp. `HttpTransport` отдаёт только код ответа, тело ответа не читает.
`readTimeout` батчей — 45 с, потому что он включает доставку тела на медленном канале
([ADR 0008](../decisions/0008-read-timeout.md)). Кастомные заголовки хранятся как `okhttp3.Headers`
([ADR 0001](../decisions/0001-headers-okhttp.md)). Публичного способа подставить свой транспорт или
таймауты нет.

## Где в коде

Пути — от `library/src/main/java/ru/wildberries/pub/analytics/`; атрибуция — от `library/src/main/java/ru/wildberries/pub/attribution/`.

- `transport/Transport.kt` → `Transport.send`
- `transport/HttpTransport.kt` → `HttpTransport`
- `transport/HttpTransport.kt` → `HttpTransport.send`
- `transport/HttpTransport.kt` → `DEFAULT_TIMEOUTS`
- `transport/HttpTimeouts.kt` → `HttpTimeouts`
- `transport/CustomHeadersRepository.kt` → `CustomHeadersRepository`
- `transport/CustomHeadersRepository.kt` → `CustomHeadersRepositoryImpl.set`
- `transport/CustomHeadersRepository.kt` → `CustomHeadersRepositoryImpl.setAll`
- `api/JsonBody.kt` → `JsonBody.writeTo`
- `impl/data/AttributionDataSourceImpl.kt` → `AttributionDataSourceImpl.createOkHttpClient`

## Как работает

1. `WBA2Config.Default` создаёт `HttpTransport()` без аргументов: `DEFAULT_TIMEOUTS` с `readTimeout` 45 с,
   `connectTimeout` 40 с и `writeTimeout` 15 с берутся из `HttpTimeouts`.
2. `SendAllAnalyticEventsOperation.sendBatch` собирает заголовки: копия `CustomHeadersRepository.current()` плюс
   `X-Api-Key` через `set`, то есть служебный ключ перетирает одноимённый кастомный заголовок
   ([send-loop.md](send-loop.md)).
3. `HttpTransport.send` строит POST с телом `JsonBody`, ждёт ответ через `await`, закрывает его и возвращает
   код. Решение «успех или повтор» принимает вызывающий: успех — ровно 200.
4. `JsonBody` не задаёт `contentLength`, поэтому OkHttp шлёт `Transfer-Encoding: chunked`; JSON пишется
   потоком прямо в сокет через `Json.encodeToStream`, копии тела в памяти нет.
5. Пул `ConnectionPool(0, 5, SECONDS)`: соединения не переиспользуются (`maxIdleConnections = 0`), а
   `keepAliveDuration` 5 с — интервал перепроверки пула, пока соединение занято. С 1 нс (до `1.0.61`)
   очистка пула крутилась вхолостую весь запрос.
6. `AttributionDataSourceImpl.createOkHttpClient` строит отдельный клиент с `HttpTimeouts()` по умолчанию
   (`readTimeout` 5 с) и тем же пулом; тело — тоже `JsonBody`.

## Правило расчёта readTimeout

`readTimeout` в OkHttp отсчитывается после записи запроса, но ядро принимает тело в сокетный буфер почти
сразу. Поэтому на медленном канале отсчёт идёт, пока тело ещё уходит. Итог: `readTimeout` ≥ размер тела /
минимальная скорость канала + 1–3 с (расчёт команды, не измерение).

- Батч до 1 МиБ (`BatchingConfig`) укладывается в 45 с при скорости от ~24 КБ/с.
- Одиночное событие ~2 МиБ (батч не меньше одного события) — от ~48 КБ/с.
- Худший цикл одного батча: 10 попыток × 45 с плюс паузы `RetryPolicy.Exponential(1.5, 2.5, 10)` ≈ 135 с
  даёт ≈ 9,75 мин (только `readTimeout`, см. [send-loop.md](send-loop.md#ловушки)) — меньше окна `JobScheduler` примерно 10 минут ([send-loop.md](send-loop.md#ловушки)).
- Пересчитать при смене лимита батча, лимита окна или при включении сжатия.

## Инварианты

- `HttpTransport()` без аргументов использует `readTimeout` 45 с; явный `HttpTimeouts()` даёт 5 с.
  (тест отсутствует)
- `send` возвращает код финального ответа; успех — только 200, всё остальное повторяется
  ([delivery-guarantees.md](../architecture/delivery-guarantees.md)). (тест отсутствует)
- `X-Api-Key` нельзя перетереть кастомным заголовком: `SendAllAnalyticEventsOperationTests.apiKeyHeaderIsNotOverriddenByCustomHeader`.
- `set` заменяет значение, `null` удаляет ключ, пустой ключ игнорируется; `setAll` заменяет значения
  переданных имён и сохраняет остальные: `CustomHeadersRepositoryTest`.
- Заголовки живут в памяти: после перезапуска процесса хост задаёт их заново. (тест отсутствует)
- В библиотеке нет ни закрепления сертификатов, ни собственных интерцепторов. (тест отсутствует)

## Ловушки

- **Два набора таймаутов.** `HttpTransport()` — 45 с, `HttpTimeouts()` — 5 с (им пользуется атрибуция). Явное
  `HttpTransport(HttpTimeouts())` вернёт короткий таймаут и дубли батчей
  ([loss-investigations.md](../architecture/loss-investigations.md)).
- **Редиректы.** `followRedirects` в библиотеке не отключается, у OkHttp он включён: POST с 301/302/303 уходит
  повтором как GET без тела, и `send` вернёт код финального ответа. Если он 200, батч засчитается доставленным
  ([ADR 0007](../decisions/0007-server-trust-boundary.md)).
- **Тело ответа не читается.** Сервер, который принял запрос и не сохранил тело, неотличим от успеха.
- **Долгие мёртвые соединения.** При 45 с «молчащий» хост обнаруживается не раньше чем через 45 с на
  попытку; переход на резервный домен ([endpoint-fallback.md](endpoint-fallback.md)) поэтому занимает минуты.
- **Интерцепторы хоста.** Публичный конструктор `HttpTransport(timeouts, appendToClient)` позволяет добавить
  интерцепторы, но `ConfigRepository` внутренний, а фабрика `WBAnalytics2(...)` конфиг не принимает: готовый транспорт в SDK
  передать нельзя ([config.md](config.md)).

## Как менять

- Новый таймаут или лимит батча — пересчитать правило выше и худший цикл; обновить
  [ADR 0008](../decisions/0008-read-timeout.md).
- Новая обработка кодов ответа — в `SendAllAnalyticEventsOperation.sendBatch`, а не в `HttpTransport`,
  который только возвращает код.
- Меняя клиент в `HttpTransport` — поправить и `AttributionDataSourceImpl.createOkHttpClient`: пул и
  таймауты там заданы отдельно.
- Новые заголовки — только через `CustomHeadersRepository`; `X-Api-Key` задаётся при отправке.

## См. также

- [send-loop.md](send-loop.md) — цикл отправки, `RetryPolicy`, окно `JobScheduler`.
- [endpoint-fallback.md](endpoint-fallback.md) — переход на резервный домен по числу неудач.
- [batching.md](batching.md) — размер батча, от которого зависит `readTimeout`.
- [ADR 0001](../decisions/0001-headers-okhttp.md), [ADR 0008](../decisions/0008-read-timeout.md).

## Открыто

- [ожидает] `followRedirects(false)` и проверка дописанности тела запроса (ANDR-113218, патч не в git).
- [идея] Публичный API таймаутов или конфига: хост задаёт `readTimeout` под свою аудиторию.
- [идея] gzip тела: бэк не поддерживает ([delivery-guarantees.md](../architecture/delivery-guarantees.md#открыто)).
