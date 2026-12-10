---
title: Public API
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/WBAnalytics2.kt
  - library/src/main/java/ru/wildberries/pub/analytics/LogLevel.kt
  - library/src/main/java/ru/wildberries/pub/analytics/WBAnalytics2Impl.kt
  - library/src/main/java/ru/wildberries/pub/analytics/WBAnalytics2Logger.kt
  - library/src/main/java/ru/wildberries/pub/analytics/Util.kt
  - library/src/main/java/ru/wildberries/pub/analytics/AnalyticsField.kt
  - library/src/main/java/ru/wildberries/pub/WBAnalytics2/FeatureInitializer.kt
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/WBAnalytics2CommonParametersTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/WBAnalytics2ProductTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/WBAnalytics2EventSizeLimitTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/WBAnalytics2LoggerTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/LogLevelTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/diagnostics/HostLoggerCompatibilityTest.kt
verified: 85126f5 2026-12-09
---

# Public API

TL;DR: хост работает с интерфейсом `WBAnalytics2`, созданным фабрикой `WBAnalytics2(...)` из `Util.kt`.
Интерфейс публичный, реализация `WBAnalytics2Impl` внутренняя. Фабрики объявлены без `@JvmOverloads`:
любая смена параметров ломает бинарную совместимость. Конфигурацию (`WBA2Config`) хост задать не может
([config.md](config.md)). `DeviceId`/`WBDeviceInfoProvider` — в артефакте `analytics-deviceid`
(compile-scope зависимость) с прежними FQN.

## Где в коде

Пути — от `library/src/main/java/ru/wildberries/`.

- `analytics/WBAnalytics2.kt` → `WBAnalytics2`
- `analytics/WBAnalytics2.kt` → `MAX_EVENT_NAME_LENGTH`
- `analytics/Util.kt` → `WBAnalytics2`
- `analytics/Util.kt` → `REQUIRED_COMMON_PARAMETERS_TIMEOUT`
- `analytics/Util.kt` → `wbAnalytics2CustomLogger`
- `analytics/Util.kt` → `MAX_COMMON_PARAMETER_KEY_LENGTH`
- `analytics/WBAnalytics2Impl.kt` → `WBAnalytics2Impl.enqueueEvent`
- `analytics/WBAnalytics2Impl.kt` → `WBAnalytics2Impl.putCommonParameter`
- `analytics/WBAnalytics2Impl.kt` → `WBAnalytics2Impl.finish`
- `analytics/LogLevel.kt` → `LogLevel`
- `analytics/WBAnalytics2Logger.kt` → `WBAnalytics2Logger`
- `WBAnalytics2/FeatureInitializer.kt` → `FeatureInitializer.create`

## Как работает

Методы `WBAnalytics2`:

| Группа | Методы |
|---|---|
| События | `logEvent` / `logImportantEvent` с `JsonObject` или `Map<String, String>` |
| Общие параметры | `setCommonParameter` (String? / Boolean / Number), `setCommonParameters(Map<String, String?>)` |
| Заголовки | `setCustomHeader(key, String?)`, `setCustomHeaders(okhttp3.Headers)` ([transport.md](transport.md), [ADR 0001](../decisions/0001-headers-okhttp.md)) |
| Расширение | `addEventEnricher(EventEnricher)` ([enrichment.md](enrichment.md)) |
| Жизнь | `isCollectionEnabled` (var), `finish()` |

Фабрики `WBAnalytics2(...)` (три перегрузки в `Util.kt`):

1. Основная возвращает `WBAnalytics2`: `context`, `apiUrlProvider` (по умолчанию `DEFAULT_PROD_URL`), `apiKey`,
   обязательный `enableAutomaticEvents`, `isCollectionEnabled = true`, `attributionStrategy`
   (по умолчанию `NotCheckAttribution`), `requiredCommonParameters = emptySet()`, `fallbackApiUrl = null`.
2. Перегрузка без `enableAutomaticEvents` и без `requiredCommonParameters` / `fallbackApiUrl`:
   делегирует в основную с `enableAutomaticEvents = false`.
3. Перегрузка с `isAttributionTrackingEnabled` и обязательным `handleAttributionLink` (без значения по
   умолчанию) возвращает `Unit`, а не `WBAnalytics2`. Нужна для обратной совместимости с WBID.

Что делает основная фабрика: проверяет `apiKey` и длины ключей `requiredCommonParameters`; регистрирует
`fallbackApiUrl` ([endpoint-fallback.md](endpoint-fallback.md)); выбирает стратегию автособытий; собирает
`WBAnalytics2Impl` и `CommonParametersGate` ([common-params-gate.md](common-params-gate.md)); запускает
`attributionStrategy` ([attribution.md](attribution.md)).

### Смежные артефакты

- `:deviceid` (`ru.wildberries.pub:analytics-deviceid`) — entry point
  `ru.wildberries.pub.analytics.device.WBDeviceInfoProvider(context)` плюс типы `DeviceId` и `WBDeviceInfoProvider`.
  `analytics` объявляет её как `api`, поэтому POM получает compile-scope `analytics-deviceid`. Детали —
  [deviceid.md](deviceid.md).
- `:splitter` (`ru.wildberries.pub:splitter`) — top-level фабрика
  `WBSplitter(context, config, withSystemLogs, systemLogsTag = "WBSplitter", connectionPool = null)`;
  вложенный `WBSplitter.Factory` удалён, `WBSplitterConfig.userId` стал `String? = null`
  (`null` -> device id). `:splitter` не зависит от `analytics`. Детали — [splitter.md](splitter.md).

`logEvent`: `enqueueEvent` проверяет длину имени (`require`, иначе `IllegalArgumentException`), при
`isCollectionEnabled == false` молча выходит, мёржит общие параметры (параметры события приоритетнее) и
кладёт событие в канал. Дальнейший путь — [event-lifecycle.md](../architecture/event-lifecycle.md).

`FeatureInitializer` (androidx.startup) на `Dispatchers.Default` поднимает граф и запускает
`WBAnalytics2SenderService` при старте процесса асинхронно (`GlobalScope`); порядок относительно вызова фабрики не
гарантирован ([threading.md](../architecture/threading.md)).

Логирование: контракт `WBAnalytics2Logger`.

- `logStrategy: LogStrategy` — единственная точка решения «логировать или нет» (`fun interface`,
  `isLoggable(level)`). Default читает deprecated `isEnabled`: `false` → `OFF`, `true` → все уровни
  безусловно (`DEBUG`, поведение 1.0.x, без сверки с платформой). Фабрики `LogStrategy(level)` и
  `LogStrategy { level }` возвращают `LevelAwareLogStrategy` — подтип с `logLevel` (порог без перебора).
  `logLevel`/`isLoggable` производны от `logStrategy` (не-`LevelAware` опрашиваются через `isLoggable`);
  SDK спрашивает её перед каждым вызовом канала.
- Каналы: `logInfo`/`logDebug`/`logWarn` (строки), `logException` (`Exception`, WARN), `logError`/`logFatal`
  (`Error` + `details`; FATAL — подтверждённая потеря). `logInfo`/`logFatal` — **default-методы**: no-op и
  делегирование в `logError`.
- Ленивые перегрузки `logX {}` — `internal`, в публичном API их нет: ни у `logInfo`/`logDebug`/`logWarn`/
  `logException`, ни DSL-билдер `logError {}`/`logFatal {}` (`ErrorLogBuilder`). Хост гейтит сам:
  `logger.logStrategy.isLoggable(level)` перед прямым вызовом канала. Хостам доступны только
  `logError(Error, details)` / `logFatal(Error, details)`.
- Встроенный `WBAnalytics2LoggerImpl` (без параметров конструктора) пишет в Logcat (`WBA2`) по тем же уровням;
  подмена — `wbAnalytics2CustomLogger`. Таблица «SDK → Molly», порог × канал — [diagnostics](diagnostics.md#уровни-логирования).
- **Хост-адаптеры:** `logFatal(Error, details)` обычно уходит в ERROR-канал хоста; при пороге `ASSERT`/выше FATAL
  пропадёт вместе с ERROR — для приёма FATAL хосту нужен собственный приоритет `ASSERT` (как у `WBAnalytics2LoggerImpl`).

### `-jvm-default=enable`

Режим `enable` генерирует JVM default-методы интерфейса **и** сохраняет `$DefaultImpls`-мосты (keep в
`consumer-rules.pro`): default-тела `logInfo` / `logFatal` резолвятся у прекомпилированных хостов 1.0.x без
`AbstractMethodError`. Режим `all-compatibility` (и старый флаг `-Xjvm-default`) в Kotlin 2.3 объявлен
deprecated, но не удалён; `enable` покрывает его семантику.

## Инварианты

- Имя события 1–120 символов (`MAX_EVENT_NAME_LENGTH`); нарушение — исключение в потоке вызывающего (тест отсутствует).
- Ключ общего параметра 1–40 символов (`MAX_COMMON_PARAMETER_KEY_LENGTH`).
- Typed-перегрузки `setCommonParameter` кладут JSON-число / булево, а не строку: `WBAnalytics2CommonParametersTest`.
- Значение `null` в `setCommonParameter` удаляет ключ: `WBAnalytics2CommonParametersTest`.
- Общие параметры собираются и при `isCollectionEnabled == false`, но не после `finish()` (тест отсутствует).
- Слишком большое событие (extras свыше `MAX_EVENT_EXTRAS_SIZE_IN_BYTES`) отбрасывается: `WBAnalytics2EventSizeLimitTest`.
- `finish()` необратим: отключает приём, отменяет scope, очищает общие параметры и enrichers (тест отсутствует).
- `isEnabled`-бридж односторонний: default `logStrategy` читает `isEnabled`, обратное запрещено (рекурсия);
  `isEnabled = true` даёт все уровни безусловно (`DEBUG`), без сверки с `log.tag`; `false` — абсолютный `OFF`
  ([diagnostics](diagnostics.md#уровни-логирования)).
- `WBAnalytics2LoggerImpl.isEnabled` = `logStrategy.logLevel != LogLevel.OFF` (`OFF` — единственный запрет) —
  [diagnostics](diagnostics.md#уровни-логирования).
- `LogLevel.priority` совпадает с `ordinal` (0…5); `LogLevel` не является ключом хранения — в БД, JSON и prefs
  он не пишется (контракт, persistence-теста нет).
- `includes` режет только `OFF` как порог: `OFF.includes(X) == false` для любого `X`, остальные уровни монотонны.
- Новые члены `WBAnalytics2Logger` — только с default-телом, `isLoggable` остаётся внутренней top-level extension:
  бинарную совместимость обеспечивают JVM default-методы и `$DefaultImpls`-мосты, а не source-level тесты.

## Ловушки

- Любое добавление, удаление или смена типа параметра фабрики меняет JVM-сигнатуру. Правила релиза — [release.md](../ops/release.md).
- Новый метод в `WBAnalytics2` ломает хостов, реализующих интерфейс (моки), и требует записи в `CHANGELOG.md`.
- Новая константа `LogLevel` бинарно совместима, но в будущем сломает исходники хоста с исчерпывающим
  `when (logLevel)`; у хоста 1.0.x такого `when` быть не может — предупреждение для будущих констант.
- Новые методы интерфейса — только с default-телом (см. инварианты).
- Фабрика не кэширует экземпляры: каждый вызов создаёт новый `WBAnalytics2Impl`. Общие у них БД, репозиторий
  заголовков и реестр enrichers ([overview.md](../architecture/overview.md)).
- Перегрузка 3 возвращает `Unit`: экземпляр хосту недоступен.
- `finish()` останавливает только свой экземпляр, но очищает общий реестр enrichers — у всех экземпляров процесса.
- `wbAnalytics2CustomLogger` — глобальная `@Volatile` переменная, подмена логгера действует на весь процесс.
- Хост 1.0.x с `isEnabled = true` продолжает получать все вызовы каналов: безусловный `DEBUG`, поведение не
  меняется; `false` — абсолютный `OFF`. `log.tag.WBA2` легаси-бридж не учитывает — порог платформы только у
  `WBAnalytics2LoggerImpl`.
- `mockk<WBAnalytics2Logger>(relaxed = true)` отдаёт `isLoggable = false`, и lazy-каналы молчат. Новые тесты
  берут логгер через `mockLogger()` (`utils/TestLogger.kt`); в нескольких старых остался `mockk(relaxed = true)`.
- `isLoggable(level)` — `internal` top-level extension (`WBAnalytics2Logger.kt:43`), члена с таким именем в
  интерфейсе нет; хосту она не видна — гейт только через `logStrategy.isLoggable(level)`. Одноимённая extension
  хоста со SDK не конфликтует.

## Как менять

1. Новый параметр фабрики — только новой перегрузкой с полным списком, старые сохранить; сверить с [release.md](../ops/release.md).
2. Новый метод интерфейса — реализовать в `WBAnalytics2Impl`, добавить тест рядом с `WBAnalytics2CommonParametersTest`.
3. Потоки и порядок — [threading.md](../architecture/threading.md); не блокировать поток вызывающего.

## См. также

- [config.md](config.md), [common-params-gate.md](common-params-gate.md), [enrichment.md](enrichment.md)
- [overview.md](../architecture/overview.md), [invariants.md](../architecture/invariants.md)
