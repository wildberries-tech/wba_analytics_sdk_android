---
title: Splitter SDK
covers:
  - splitter/src/main/java/ru/wildberries/pub/splitter/
tests:
  - splitter/src/test/java/ru/wildberries/pub/splitter/
verified: 8b6b2c3 2026-12-09
---

# Splitter SDK

TL;DR: `:splitter` — артефакт `ru.wildberries.pub:splitter` для A/B; HTTP API v2 (`GET /v2/result`,
один `X-API-KEY`), плоский `type -> key -> value`; Room — единственный источник правды, TTL 1 ч,
инстанс immutable. `userId` опционален: `null` подставляет общий device id. Top-level фабрика
`WBSplitter(...)` заменяет `WBSplitter.Factory`.

## Координаты

- Артефакт `ru.wildberries.pub:splitter` (AAR + POM + sources JAR); версия — Gradle-свойство
  `wb.splitter.version`; `implementation("ru.wildberries.pub:splitter:<версия>")`.
- Зависит от `ru.wildberries.pub:analytics-deviceid` (`implementation`, runtime scope) и не зависит от
  `:library`. Публикация — `:splitter:publishReleasePublicationToPublicRepository` в `library/releases`
  ([release.md](../ops/release.md); см. [README](../../README.md), [deviceid.md](deviceid.md)).

## Где в коде

Пути — от `splitter/src/main/java/ru/wildberries/pub/splitter/`.

- `api/` → `WBSplitter`, `WBSplitterConfig`, `SplitterFetchState`, `SplitterFetchResult`, `SplitterFetchError`,
  `ConfigError`, `SplitterConfigException`; top-level фабрика `WBSplitter(...)` — в `WBSplitterFactory.kt`.
- `impl/` → `SplitterContainer` (процессный синглтон), `WBSplitterImpl`, `SplitterLogger`.
- `impl/data/` → `SplitterRepository` (джобы/состояние фетча/purge), `SplitterPropertyDao`, `SplitterDatabase`, `SplitterRemoteDataSource`.

## Публичный контракт

Семь публичных типов: `WBSplitter`, `WBSplitterConfig`, `SplitterFetchState`, `SplitterFetchResult`,
`SplitterFetchError`, `ConfigError`, `SplitterConfigException`, плюс top-level фабрика `WBSplitter(...)`.

`WBSplitterConfig(apiKey, fetchUrl = DEFAULT_PROD_URL, userId = null, wbUserId = null, appVersion = null)` —
инстанс неизменяем: смена `userId`/окружения — новый `WBSplitter(...)`. `apiKey` — один `X-API-KEY` дословно;
`fetchUrl` — полный URL `/v2/result` (прод `https://splitter.wb.ru/v2/result`, стенд — явно); `userId` —
`X-USER-ID` дословно, `null` -> общий device id ([deviceid.md](deviceid.md)); `wbUserId` — `X-WB-USER-ID` и
`X-USERID` (оба или ни одного); `appVersion` — `X-APP-VERSION` дословно.

- `suspend getProperties(type)`, `suspend getProperty(type, key)` — читают Room, `null` при отсутствии;
- `observePropertiesForType(type)`, `observeProperties()`, `observeProperty(type, key)` — Flow из Room;
- `requestPropertiesFetch(): Long` — стартует фетч или присоединяется к текущему и возвращает `attempt` id;
  свежий кэш сеть не вызывает; не ждёт и не бросает;
- `observeFetchState(): StateFlow<SplitterFetchState>` — состояние identity: `Idle`, `Loading(attempt)`,
  `Done(attempt, result)`; начальное значение — `Idle`, новый коллектор получает текущее (replay).

`SplitterFetchState`: `Idle` — попыток ещё не было; `Loading(attempt)` — старт (ровно раз); `Done(attempt, result)` —
ровно один результат на попытку; `attempt` — `Long` на identity, с 1, +1 на каждый фетч, входит в оба значения,
поэтому повторные одинаковые исходы не теряются. `SplitterFetchResult`: `Success(true)` (200/204), `SkippedFreshCache`
(TTL, без сети), `Failure(error)`. `SplitterFetchError`: `Unauthorized` (401), `Http(code)`, `InvalidResponse`, `Network`.

`WBSplitter(context, config, withSystemLogs, systemLogsTag = "WBSplitter", connectionPool = null)` —
синхронная фабрика: резолвит `userId`, валидирует конфиг и запускает фетч, если в Room нет свежего ответа.
`connectionPool` — host-пул OkHttp (не закрывается; `null` — свой `ConnectionPool(0, 1, NANOSECONDS)`).
`withSystemLogs` обязателен.

`userId` резолвится после статических проверок: `null` -> `WBDeviceInfoProvider(context).getDeviceId().id`
(один вызов), явное значение уходит как есть. Резолвленный copy передаётся в данные; публичный объект конфига не мутируется.

## Валидация

Фабрика синхронно при первой ошибке бросает `SplitterConfigException` (подтип `IllegalArgumentException`)
с кодом `ConfigError`; для `userId = null` id-проверки идут после резолва. Short-circuit:
`API_KEY_BLANK` -> `API_KEY_UNSAFE` -> `USER_ID_BLANK` -> `USER_ID_UNSAFE` -> `WB_USER_ID_UNSAFE` ->
`APP_VERSION_UNSAFE` -> `FETCH_URL_INVALID` -> `FETCH_URL_WRONG_PATH`.

| ConfigError | Условие |
|---|---|
| `API_KEY_BLANK` | `apiKey.isBlank()` |
| `API_KEY_UNSAFE` | `apiKey` не матчит `^[A-Za-z0-9._-]+$` |
| `USER_ID_BLANK` | явный `userId.isBlank()`; резолвленный device id пуст (защита) |
| `USER_ID_UNSAFE` | символ `userId` (явного или резолвленного) вне `0x20..0x7E` |
| `WB_USER_ID_UNSAFE` | `wbUserId` non-blank и вне `0x20..0x7E` |
| `APP_VERSION_UNSAFE` | `appVersion` non-blank и вне `0x20..0x7E` |
| `FETCH_URL_INVALID` | не https, пустой, с userinfo, не абсолютный или не парсится |
| `FETCH_URL_WRONG_PATH` | путь (один хвостовой `/` срезан) не заканчивается на `/v2/result` |

Сообщение — ровно `Invalid WBSplitterConfig: <code>`, без значений полей (PII). Сеть и Room не трогаются.

## Заголовки и URL

| Заголовок | Источник | Условие |
|---|---|---|
| `X-API-KEY` | `apiKey` | всегда, ровно один ключ |
| `X-USER-ID` | резолвленный `userId` (device id при `null`) | всегда |
| `X-WB-USER-ID` / `X-USERID` | `wbUserId` | если non-blank, оба |
| `X-APP-VERSION` | `appVersion` | если non-blank, дословно |
| `SITE-LOCALE` | `Locale.getDefault().language.lowercase(Locale.ROOT)` | всегда; язык (`ru`), не страна; override нет |

`X-CLIENT-ID` и `Wb-AppVersion` не отправляются; URL уходит дословно, путь не склеивается.

## Как работает

1. Room — единственный источник правды. Инстанс ничего не держит в памяти: `get*` и `observe*`
   читают таблицы напрямую.
2. `SplitterRepository` (один на процесс) держит на identity `IdentityState` (`attempts: AtomicLong` +
   `StateFlow<SplitterFetchState>`) и `InFlight(attempt, Job)`. `SplitterIdentity` — из `apiKey`, резолвленного
   `userId` и нормализованного `wbUserId`; состояние фетча — единственное, что не персистится.
3. Фетч в `Dispatchers.IO`. Если `InFlight` identity ещё активен — новый вызов его не создаёт и
   возвращает тот же `attempt`: все инстансы одной identity делят один запрос и один `Done`.
4. `runFetch`: `Loading(attempt)` -> `getSnapshot` -> freshness по TTL -> `GET` -> `replacePropertiesAndTouch`
   -> `Done(attempt, Success(true))`; TTL-fresh -> `Done(attempt, SkippedFreshCache)`. `getSnapshot` и
   `replacePropertiesAndTouch` (строки + `fetchedAt`) — каждая одной транзакцией.
5. `200` — `type -> key -> value` и `fetchedAt` в одной транзакции; `[]` — валидный пустой ответ;
   `204` — строки удалены, `fetchedAt = now`, до TTL сеть не нужна, `getProperties(type)` -> `null`;
   при дубле ключа в группе побеждает первое значение.
6. Ошибка — строки и `fetchedAt` без изменений, ответ из Room, завершается `Done(attempt, Failure(error))`.
7. Stale-purge — раз на процесс, на первом `fetch`.

## TTL и ошибки

TTL — 1 ч (`SPLITTER_CACHE_TTL_MS`), гейтит только сеть и не вытесняет значения. Источник правды —
`splitter_fetch_metadata.fetchedAt` в Room: кэш и свежесть переживают рестарт и общие для identity.

| Состояние | Поведение |
|---|---|
| FRESH (`now - fetchedAt < TTL`, в т.ч. отрицательный возраст) | сеть не вызывается; `Done(SkippedFreshCache)` |
| STALE (возраст >= TTL) | stale отдаётся сразу, ровно одна попытка |
| NO_METADATA | ответа нет; одна попытка |
| Ошибка | stale видим, `fetchedAt` не продлевается, `Done(Failure)` |
| `204` | пустой свежий кэш: `null` по типу, сеть не нужна до TTL |

Автоматических ретраев и backoff нет; `force`-флага нет. Ошибки логируются PII-safe и завершают попытку
`Done(Failure)` в `observeFetchState()`; `CancellationException` пробрасывается без `Done` (остановка scope/процесса).

## Хранилище

- Room `ru.wildberries.pub.splitter.lib.db` v1: `splitter_properties` (`apiKey`,`userId`,`wbUserId`,
  `abTestGroupType`,`key`,`value`) и `splitter_fetch_metadata` (`apiKey`,`userId`,`wbUserId`,`fetchedAt`);
  одна metadata-строка на identity даже при пустом ответе.
- Строки и timestamp скоупятся полной идентичностью: `userId` + нормализованный `wbUserId`
  (`null` и `""` эквивалентны); строки чужой identity не трогаются.
- `1.json` перегенерирован под две сущности; `fallbackToDestructiveMigration(dropAllTables = true)`
  остаётся — модуль не выпущен, dev-БД пересоздаются.
- Identities без фетча 7 дней (строго `< cutoff`) purged раз на процесс (первый `fetch`), кроме активной.

## Транспорт и безопасность

- `https` обязателен; `userinfo` в URL запрещён: иное -> `ConfigError.FETCH_URL_INVALID` на create (без сети).
- Redirects не следуются (`followRedirects`/`followSslRedirects` = false); `3xx` -> `SplitterFetchError.Http(code)`.
- `apiKey` — `^[A-Za-z0-9._-]+$` (`ConfigError.API_KEY_UNSAFE`); сообщения PII-free (`error.name`, без значений).
- `WBSplitterConfig.toString()` маскирует apiKey/userId/wbUserId (`***`); сырые значения не попадают в логи/краши.
- Битое/пустое тело -> `SplitterFetchError.InvalidResponse`; прочий non-IO runtime-сбой -> `Network`
  (тихий no-op запрещён).

## Требования хоста

- `minSdk` >= 24.
- OkHttp 4.12 — `api` (публичный `ConnectionPool` в `WBSplitter(...)`); таймауты 40/15/15 с;
  `connectionPool = null` -> свой пул, host-пул SDK не закрывает.
- `kotlinx-serialization-json` — `implementation`: только внутренние wire-DTO.
- `ru.wildberries.pub:analytics-deviceid` — `implementation` (runtime scope); доступен транзитивно, но
  splitter-only хосту отдельная зависимость не нужна.
- Выход из аккаунта/смена пользователя — новый `WBSplitter(...)` с другим `userId`; строки прежней
  identity остаются в Room до 7-дневного purge и не влияют на новую.
- Бэкап: host исключает `ru.wildberries.pub.splitter.lib.db` (+`-wal`/`-shm`) из Auto Backup.

## Отличия от iOS (IOS-69216)

- Нет генерации `userId`: blank -> `ConfigError.USER_ID_BLANK`, запрос не уходит.
- Нет типизированного доступа (`getInt`/`getDouble`/`getBoolean`/`getJson`): только сырой `String`.
- Нет `clearCache`: кэш переживает TTL и заменяется ответом сервера (`204` — пустой ответ).

## Инварианты

- Единственный endpoint — `/v2/result`; один экземпляр — один `apiKey`, слияния ключей нет.
- Room — единственный источник правды; инстанс держит только `config` и `identity` (оба `val`).
- Один `SplitterRepository` на процесс; два инстанса одной identity делят одну джобу фетча, один
  `attempt` и одинаковые строки и состояние.
- `close()` нет: джобы живут в scope контейнера, Room — 7-дневный purge; `OkHttpClient` — свой у
  каждого `WBSplitter(...)`, не освобождается.
- `ru.wildberries.pub.splitter.api.*` — публичная поверхность; `impl.*` — внутренняя реализация.
- Стабильны: БД `ru.wildberries.pub.splitter.lib.db`, таблицы `splitter_properties` и
  `splitter_fetch_metadata`, схема v1. `:splitter` не зависит от `:library`; его
  единственная зависимость по device id — `analytics-deviceid`.
- Провайдер device id не резолвится, если `userId` явный; ошибка статической конфигурации валится до
  обращения к провайдеру. Тест: `WBSplitterFactoryTest`.
- Логирование своё (`SplitterLogger`, тег `WBSplitter` при `withSystemLogs`); в логи не попадают
  ключ, user id, значения заголовков и payload.

## Как менять

- Код — только в `splitter/src/**`, пакеты сохранять; `api/` — публичная поверхность (7 типов и фабрика
  `WBSplitter(...)`).
- Состояние — только в Room; `SplitterRepository` держит джобы и состояние фетча, `SplitterContainer` —
  scope/clock и фабрики logger/remote.
- Схема Room/тесты/публикация: `splitter/schemas/` при изменении сущностей (миграций до релиза
  нет), `:splitter:testDebugUnitTest`, `:splitter:detekt`, тег `splitter-<semver>`.

## См. также

- [deviceid.md](deviceid.md) — источник device id для `userId = null`.
- [INDEX](../INDEX.md) — навигация по базе знаний; [README](../../README.md) — подключение и публикация.
