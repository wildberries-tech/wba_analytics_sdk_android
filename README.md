# WB Analytics 2 Android Client
[![en](https://img.shields.io/badge/lang-en-red.svg)](https://github.com/wildberries-tech/wba_analytics_sdk_android/blob/develop/README-en.md)
[![version](https://img.shields.io/badge/version-1.0.67-blue.svg)](./library/releases/ru/wildberries/pub/analytics/1.0.67)

Клиентская андроид библиотека для Wildberries аналитики.

## Подключение библиотеки

Библиотеку можно подключить через Maven-репозиторий в GitHub или напрямую файлом AAR.

### Способ 1: Подключение через Maven (Рекомендуемый)

Добавьте репозиторий в `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            name = "WBAnalytics2"
            url = uri("https://raw.githubusercontent.com/wildberries-tech/wba_analytics_sdk_android/develop/library/releases")
        }
    }
}
```

В `build.gradle.kts` вашего модуля добавьте зависимость:

```kotlin
dependencies {
    implementation("ru.wildberries.pub:analytics:1.0.67")
}
```

### Способ 2: Прямое подключение AAR

Вы можете скачать файл `.aar` напрямую из репозитория:
- [Актуальный релиз 1.0.67](library/releases/ru/wildberries/pub/analytics/1.0.67)
- [Архив версий](library/releases/ru/wildberries/pub/analytics)

Поместите файл в папку `app/libs/` и добавьте зависимость:

```kotlin
dependencies {
    implementation(files("libs/analytics-1.0.67.aar"))
}
```

## Splitter SDK (`ru.wildberries.pub:splitter`)

A/B-эксперименты — отдельный артефакт `ru.wildberries.pub:splitter` с независимой версией.
Он публикуется в тот же Maven-репозиторий, что и `analytics`, поэтому настройка репозитория
из раздела «Подключение библиотеки» выше подходит и для него. После этого добавьте зависимость:

```kotlin
dependencies {
    implementation("ru.wildberries.pub:splitter:1.0.0")
}
```

`splitter` и `analytics` можно держать в одной сборке: namespace'ы разные, ресурсов в AAR нет,
Android-компоненты не пересекаются, а общий `ru.wildberries.pub:analytics-deviceid` и OkHttp 4.12
Gradle сведёт к одной версии. Если подключён только `splitter`, `analytics-deviceid` придёт
транзитивно — отдельная зависимость не нужна.

Локально версия — свойство `wb.splitter.version` (сейчас `1.0.0`); публикация — задача
`:splitter:publishReleasePublicationToPublicRepository` в `library/releases`.
Детали — [docs/subsystems/splitter.md](docs/subsystems/splitter.md).

Только HTTP API v2: `GET /v2/result`, один `X-API-KEY`. `fetchUrl` обязателен (полный URL, путь
`/v2/result`). Top-level `WBSplitter(...)` синхронно бросает `SplitterConfigException`
(подтип `IllegalArgumentException`) с кодом `ConfigError`: `API_KEY_BLANK`, `API_KEY_UNSAFE`,
`USER_ID_BLANK`, `USER_ID_UNSAFE`, `WB_USER_ID_UNSAFE`, `APP_VERSION_UNSAFE`,
`FETCH_URL_INVALID`, `FETCH_URL_WRONG_PATH`; сообщение без значений полей. Дефолта и публичных
констант окружений нет; для двух сервисов — два экземпляра.

`apiKey` — один ключ дословно; `userId` — `X-USER-ID`, опционален: `null` -> общий device id,
явная пустая строка -> `USER_ID_BLANK`; `wbUserId` — `X-WB-USER-ID` + `X-USERID` (оба или ни одного);
`appVersion` — `X-APP-VERSION` дословно. `SITE-LOCALE` — `Locale.getDefault().language` в lowercase
(`ru`), это язык, не страна; `X-CLIENT-ID` и `Wb-AppVersion` не отправляются.

`requestPropertiesFetch(): Long` — фоновый фетч, не ждёт и не бросает; свежий кэш (TTL 1 час)
сеть не вызывает. Возвращает `attempt` id: параллельный вызов на ту же identity присоединяется к
текущей попытке и возвращает тот же id, новый фетч — следующий `attempt` (с 1, монотонно).
`observeFetchState(): StateFlow<SplitterFetchState>` отдаёт `Idle` / `Loading(attempt)` /
`Done(attempt, result)`, где `result` — `Success(refreshed = true)` (200/204), `SkippedFreshCache`
(TTL) или `Failure(Unauthorized|Http(code)|InvalidResponse|Network)`; `.value` доступен без подписки,
а `attempt` в значении не даёт потерять повторные одинаковые исходы. Room — единственный источник правды:
`get*` и `observe*` читают её напрямую, инстанс неизменяем (`config` задаётся при создании).

```kotlin
val sharedPool = OkHttpClient().connectionPool           // один пул на приложение
val splitter = WBSplitter(
    context = context,
    config = WBSplitterConfig(
        apiKey = "key_a",                              // X-API-KEY, ровно один ключ
        fetchUrl = "https://splitter.wb.ru/v2/result", // по умолчанию прод; для стенда задать явно
        userId = "user-123",                           // X-USER-ID; null -> device id
        wbUserId = wbUserId,                           // X-WB-USER-ID + X-USERID (опционально)
        appVersion = "7.4.8000",                       // X-APP-VERSION (опционально)
    ),
    withSystemLogs = true,
    connectionPool = sharedPool,                       // опционально; null — свой пул SDK
)

val value = splitter.getProperty("type", "key")       // сырая строка
val attempt = splitter.requestPropertiesFetch()        // id общей попытки; результат — через observe*
splitter.observeFetchState().collect { state -> render(state) }
```

`WBSplitter(...)` фетчит, если в Room нет ответа свежее 1 часа. `connectionPool` — host-пул OkHttp
(SDK не закрывает и не мутирует; `null` — свой `ConnectionPool(0, 1, NANOSECONDS)`); таймауты
40/15/15 с (connect/read/write) всегда SDK-таймауты. Смена `userId`/окружения — новый
`WBSplitter(...)`; два инстанса одной identity делят один запрос и видят один кэш.

Требования: `minSdk` >= 23, OkHttp 4.12 через `api`; device id приходит транзитивно из
`ru.wildberries.pub:analytics-deviceid`. Подключение и публикация — выше, полный контракт — в
[docs/subsystems/splitter.md](docs/subsystems/splitter.md).

## Device ID (`ru.wildberries.pub:analytics-deviceid`)

Стабильный идентификатор устройства — отдельный артефакт с независимой версией:

```kotlin
dependencies {
    implementation("ru.wildberries.pub:analytics-deviceid:1.0.0")
}
```

Локально версия — свойство `wb.deviceid.version`; публикация — задача
`:deviceid:publishReleasePublicationToPublicRepository` в `library/releases`. Публикуется первым:
на него ссылаются POM `analytics` и `splitter`. `analytics` подключает его транзитивно
(`api`, compile scope), `splitter` — через `implementation` (runtime scope); splitter-only хосту
отдельная зависимость не нужна.

Публичная поверхность: `DeviceId`, интерфейс `WBDeviceInfoProvider` и top-level фабрика
`WBDeviceInfoProvider(context)` (процессный синглтон). id хранится в `SharedPreferences`
`ru.wildberries.pub.analytics.prefs` (ключ `randomDeviceId`) и не меняется у существующих установок;
`isUserNew` — `true` весь первый процесс после установки. Детали —
[docs/subsystems/deviceid.md](docs/subsystems/deviceid.md).

## Использование библиотеки

### Получение экземпляра

Обычно экземпляр `WBAnalytics2` предоставляется через DI (например, Hilt/Dagger):

```kotlin
@Inject
lateinit var analytics: WBAnalytics2
```

Или можно создать вручную:

```kotlin
val analytics = WBAnalytics2(
    context = context,
    apiUrlProvider = { "https://a.wb.ru/m/batch" }, // URL для отправки событий
    apiKey = "ВАШ_API_KEY",                         // Ваш API-ключ
    isCollectionEnabled = true                       // Включить/отключить сбор событий
)
```

В реальных проектах часто используется DI и провайдеры, где параметры могут подставляться
динамически, например:

```kotlin
return WBAnalytics2(
    context = context,
    apiUrlProvider = { infraLocalizationUrlOverride.overrideIfNeeded(DEFAULT_PROD_URL) },
    apiKey = "ВАШ_API_KEY",
    isCollectionEnabled = true,
)
```

**Пояснения к параметрам конструктора:**

- `apiUrlProvider` — функция, возвращающая URL для отправки аналитики (обычно
  `"https://a.wb.ru/m/batch"`).
- `apiKey` — API-ключ для авторизации в сервисе аналитики.
- `enableAutomaticEvents: Boolean` — включите (`true`) для автоматического отслеживания установок, запусков приложения и времени активности. Если ваш продукт — библиотека для интеграции, держите `false`. По умолчанию `false`.
- `isCollectionEnabled` — флаг, отвечающий за то, включена ли обработка событий по умолчанию (можно
  менять в рантайме).
- `requiredCommonParameters: Set<String>` — ключи общих параметров, без которых события не должны уходить
  (см. [Обязательные общие параметры](#обязательные-общие-параметры)). По умолчанию пусто.
- `fallbackApiUrl: String?` — резервный URL отправки (полный, https). По умолчанию `null` (см. [Резервный домен](#резервный-домен)).

### Резервный домен

Если задан `fallbackApiUrl`, SDK переключает отправку на резервный URL до перезапуска процесса,
когда 3 попытки отправки батча подряд не прошли, а в момент каждой из них активная сеть прошла проверку
доступа в интернет. Считаются сетевые ошибки (соединение, DNS, таймауты, SSL) и ответы HTTP 5xx. Ответ с кодом ниже 500 означает,
что хост доступен: такой ответ и попытка без интернета обнуляют счётчик.

```kotlin
val analytics = WBAnalytics2(
    context = context,
    apiUrlProvider = { "https://a.wb.ru/m/batch" },
    fallbackApiUrl = "https://afb.wb.ru/m/batch",
    apiKey = "ВАШ_API_KEY",
    isCollectionEnabled = true,
)
```

## Конфигурация аналитики (WBA2Config)

В текущей версии используется стандартная конфигурация `WBA2Config.Default`, параметры которой
подобраны для оптимальной работы библиотеки. В будущем планируется добавить возможность
конфигурирования этих параметров извне.

### Значения по умолчанию (WBA2Config.Default):

- **delays: SendingDelays**
    - `delayBetweenBatches = 2 секунды` — задержка между отправкой отдельных батчей (пакетов)
      событий.
    - `delayBetweenOperations = 10 секунд` — задержка после одной полной операции отправки всех
      событий из БД.
    - `initialDelay = 2 секунды` — первоначальная задержка перед началом отправки.

- **batching: BatchingConfig**
    - `maxEventsInBatch = 200` — максимальное количество событий в одном батче.
    - `maxBatchSizeInBites = 1_048_576` (1 МБ) — максимальный размер батча в байтах (если событие
      больше — оно отправится отдельно).

- **maxEventsInCache = 10_000** — максимальное количество событий, которые могут храниться в
  локальном кеше (БД).

- **retryPolicy: RetryPolicy.Exponential**
    - `attempts = 10` — количество попыток отправки.
    - `base = 1.5` — база экспоненты для расчёта задержки между попытками.
    - `additional = 2.5` — дополнительная задержка.
    - Минимальная задержка: 4 сек, максимальная: ~60 сек, общая длительность всех попыток: ~115 сек.

- **transport: HttpTransport** — отправка событий по HTTP через OkHttp.

> ⚠️ В будущем планируется добавить возможность конфигурирования этих параметров через внешний
> интерфейс или DI.

### Логирование событий

#### Простое событие

```kotlin
analytics.logEvent("screen_open", mapOf("screen" to "Main"))
```

#### Сложное событие (например, покупка)

> **Примечание:**
> Для сериализации сложных параметров и построения JSON-структур
> используется [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization). Эта
> библиотека уже входит в зависимости WBAnalytics2, но если вы строите свои структуры, убедитесь, что
> она также доступна в вашем проекте.

```kotlin
analytics.logEvent(
    name = "purchase",
    parameters = buildJsonObject(
        buildJsonObject {
            put("currency", "RUB")
            put("transactionId", 123456)
            putJsonArray("items") {
                add(buildJsonObject {
                    put("id", "1234")
                    put("name", "Носки")
                    put("category", "Одежда")
                    put("brand", "Wildberries")
                    put("variant", "Черный")
                    put("price", 1234)
                    put("quantity", 3)
                })
            }
        }
    )
)
```

#### Установка общих параметров

```kotlin
analytics.setCommonParameter("client_id", "123")
analytics.setCommonParameters(mapOf("user_id" to "456", "app_version" to "1.2.3"))

// типизированные значения попадают в JSON события как число/boolean, а не строка
analytics.setCommonParameter("vpn_status", 1)
analytics.setCommonParameter("is_authorized", true)

// удаление параметра любого типа
analytics.setCommonParameter("vpn_status", null)
```

#### Обязательные общие параметры

Общие параметры подмешиваются в событие в момент `logEvent`. Если приложение выставляет их
асинхронно (например, `client_id` читается из БД), самые ранние события — пуши при закрытом
приложении, автоматические события SDK — могут уйти без них. Чтобы этого не происходило,
перечислите такие ключи при создании экземпляра:

```kotlin
val analytics = WBAnalytics2(
    context = context,
    apiKey = "ВАШ_API_KEY",
    enableAutomaticEvents = true,
    requiredCommonParameters = setOf("client_id", "lang", "country"),
)
```

SDK придержит обработку событий, пока каждый из ключей не будет присвоен через
`setCommonParameter` / `setCommonParameters` (значение `null` тоже считается присвоением —
так, например, помечают анонимного пользователя), после чего допишет в накопленные события
отсутствующие общие параметры. Ожидание одноразовое и ограничено
`REQUIRED_COMMON_PARAMETERS_TIMEOUT` (5 секунд): если какой-то ключ так и не был выставлен,
в лог пишется предупреждение, события уходят как есть, а дальше обрабатываются без задержки.

Приоритеты не меняются: явные параметры события и общие параметры, уже известные на момент
`logEvent`, остаются как были — дописываются только недостающие ключи.

#### Кастомные HTTP-заголовки (например, антибот-токен)

```kotlin
import okhttp3.Headers

analytics.setCustomHeader("X-Wbaas-Token", token)
// или несколько сразу:
analytics.setCustomHeaders(
    Headers.Builder()
        .add("X-Wbaas-Token", token)
        .build()
)
```

Для удаления заголовка передайте `null`:

```kotlin
analytics.setCustomHeader("X-Wbaas-Token", null)
```

#### Обогащение событий (EventEnricher)

Если какое-то событие нужно дополнить общими полями динамически (например, Experiment-флаги), зарегистрируйте enricher:

```kotlin
import kotlinx.serialization.json.JsonPrimitive
import ru.wildberries.pub.analytics.AnalyticsField
import ru.wildberries.pub.analytics.EventEnricher

analytics.addEventEnricher { eventName, _ ->
    listOf(
        AnalyticsField("ab_test_flag", JsonPrimitive("value")),
    )
}
```

Enricher не может перезаписать существующие параметры события — только добавить отсутствующие.

#### Отключение/включение сбора событий

```kotlin
analytics.isCollectionEnabled = false // или true
```

#### Завершение работы аналитики навсегда

```kotlin
analytics.finish()
```

### Логирование и диагностика

SDK логирует сбои и потери через `WBAnalytics2Logger`. Уровни `LogLevel` (возрастание подробности):
`OFF` → `FATAL` → `ERROR` → `WARN` → `INFO` → `DEBUG`; тот же набор, что у Molly, маппинг 1:1.
Матрица каналов, резолв уровня и механика FATAL — [diagnostics](docs/subsystems/diagnostics.md#уровни-логирования).

Встроенный логгер пишет в Logcat с тегом `WBA2`: в debug-сборке всегда `DEBUG`, в release уровень берётся
из `log.tag.WBA2` без пересборки (без свойства — `INFO`, раньше в release логирования не было;
`S`/`SUPPRESS` — единственный способ `OFF`). Уровня выше `DEBUG` нет: `V`/`VERBOSE` разрешается в `DEBUG`.

```bash
adb shell setprop log.tag.WBA2 DEBUG   # подробный лог, включая JSON событий
adb shell setprop log.tag.WBA2 WARN    # предупреждения и выше, без JSON
adb shell setprop log.tag.WBA2 ASSERT  # только потери данных (FATAL)
adb shell setprop log.tag.WBA2 S       # тишина (только release: в debug-сборке уровень всегда DEBUG)
```

`F`/`ASSERT` — рабочий порог для потерь: FATAL идёт через `Log.println(Log.ASSERT, …)` (logcat метка `F/`),
stacktrace вклеен в текст сообщения.

Свой логгер — `wbAnalytics2CustomLogger`; SDK спрашивает уровень перед каждым вызовом:

```kotlin
wbAnalytics2CustomLogger = object : WBAnalytics2Logger {
    override val logStrategy: LogStrategy = LogStrategy(LogLevel.WARN)
    override fun logDebug(message: String) { Log.d("AppLogger", message) }
    override fun logWarn(message: String) { Log.w("AppLogger", message) }
    override fun logError(e: Error, details: Map<String, String>) { Log.e("AppLogger", "$details", e) }
    override fun logException(e: Exception) { Log.w("AppLogger", e) }
    // logInfo/logFatal — default-методы: без переопределения logInfo молчит, logFatal делегирует в logError.
}
```

Единственная точка решения «логировать или нет» — `logStrategy: LogStrategy` (`fun interface`, `isLoggable(level)`);
`logLevel` считается из неё, поэтому переопределять нужно только `logStrategy`. `LogStrategy(level)` —
фиксированный порог, `LogStrategy { level }` — вычисляемый на каждое решение. Ленивые перегрузки `logX { }` —
`internal`, в публичном API их нет: дорогое сообщение гейтится вручную —
`if (logStrategy.isLoggable(level))`. Каналы — [public-api](docs/subsystems/public-api.md#как-работает).

Ломка исходников при обновлении SDK (бинарная совместимость сохраняется):

- Новая константа `LogLevel` в будущем сломает исходники хоста с исчерпывающим `when (logLevel)` без `else`:
  у хоста 1.0.x такого `when` быть не может, правило — на будущее.
- Переопределение deprecated `isEnabled` даёт предупреждение компилятора; при `allWarningsAsErrors`/`-Werror`
  сборка упадёт. Перейдите на `logStrategy`.
- Семантика legacy `isEnabled` — как в 1.0.x: `true` логирует всё безусловно (без учёта `log.tag.WBA2`),
  `false` — полное выключение. Хост с `isEnabled = true` продолжает получать все вызовы каналов.

### Диагностика потерь событий

Сбои и потери приходят через обычные методы `WBAnalytics2Logger` (новые реализовывать не нужно): FATAL —
`logFatal(e, details)` (подтверждённая потеря), ERROR — `logError(e, details)` (`e.message` начинается с
`[wba_*]`), WARN — одна строка `logWarn(message)` (`[wba_send_failed] … code=500, attempts=10, …`).
Во всех записях есть `sdk_version`; запись доходит, только если `logLevel` достигает её уровня.
Каталог маркеров (когда, какие атрибуты) — [diagnostics](docs/subsystems/diagnostics.md#каталог-маркеров).

| Маркер | Уровень |
|---|---|
| `wba_queue_eviction`, `wba_insert_failed` | FATAL |
| `wba_endpoint_fallback` | ERROR |
| `wba_send_failed`, `wba_send_loop_restarted` | WARN |

Очистка очереди — после каждой попытки отправить батч: при исправном сервере ушедшие события не удаляются.
Ошибки отправки не дублируются в `logException` на каждую попытку — одна `wba_send_failed` на исход батча.

### Описание параметров

- **name** — имя события (от 1 до 40 символов).
- **parameters** — карта параметров (ключ — строка, значение — строка или сериализуемый объект).
- Для сложных событий используйте сериализацию в `JsonObject`.
- Поддерживаются вложенные структуры (см. пример покупки).

### Примеры событий из реального кода

- Открытие экрана:  
  `analytics.logEvent("Lottery_V", mapOf("name" to "Лотерея", "circulation" to "123"))`
- Покупка:  
  (см. пример выше)
- Клик по баннеру:  
  `analytics.logEvent("Banner_T", mapOf("banner_id" to "789", "location" to "main"))`

### События атрибуции переходов

> [!IMPORTANT]
> События ниже **обязательны для корректной атрибуции** переходов пользователя в приложение.

#### 1. Открытие по ссылке / диплинку (`dynamic_link_app_open`)

Отправляется при открытии приложения по динамической ссылке или перехваченному диплинку.

| Параметр | Тип | Описание |
| --- | --- | --- |
| `link` | String | URL, по которому было открыто приложение |
| `referrerURL` | String | Referrer ссылки, по которой было открыто приложение (опционально) |

Пример отправки:
```kotlin
analytics.logEvent(
    "dynamic_link_app_open",
    mapOf(
        "link" to "https://wb.ru/product/12345",
        "referrerURL" to "https://yandex.ru"
    )
)

// Или через функцию-расширение:
analytics.logDeepLink(uri = intent.data, referrerUrl = referrerUri?.toString())
```

#### 2. Открытие из push-уведомления (`dynamic_push_app_open`)

Отправляется при открытии приложения по клику на push-уведомление.

| Параметр | Тип | Описание |
| --- | --- | --- |
| `link` | String | Путь URL пуша (deeplink / URL) |
| `push` | String | Текст или заголовок push-уведомления |

Пример отправки:
```kotlin
analytics.logEvent(
    "dynamic_push_app_open",
    mapOf(
        "link" to "https://wb.ru/promo/sale",
        "push" to "Скидки до 70% на всё!"
    )
)

// Или через функцию-расширение:
analytics.logPushOpen(link = pushUrl, push = pushText)
```

### Автоматические системные события

> **enableAutomaticEvents** — включает отправку автоматических событий (по умолчанию `false`).  
> Если хотите отправлять автоматические события — укажите `true` у этого флага.  
> Если ваш продукт будет интегрироваться в другой продукт — оставьте положение флага неизменным (`false`), при изменении у интегрируемых продуктов сбор аналитики может работать нестабильно.  
> В объекте `meta` каждого батча передаётся ключ `enable_automatic_events` со значением `true` или `false`.

SDK автоматически собирает и отправляет базовые системные события жизненного цикла приложения для каждого инициализированного инстанса:

#### 1. Первый запуск приложения (`first_open`)
- **Триггер:** Отправляется автоматически один раз при самом первом запуске приложения на устройстве.
- **Параметры:** без параметров (`{}`).

#### 2. Запуск приложения (`application_start`)
- **Триггер:** Отправляется автоматически при инициализации экземпляра аналитики.
- **Параметры:**
  | Параметр | Тип | Описание |
  | --- | --- | --- |
  | `start_location` | String | Локация старта: `"foreground"` (запуск с активным экраном) или `"background"` (фоновый старт, push-сервис и т.д.) |
  | `cpu` | Double / Number | Максимальная тактовая частота процессора в GHz (например, `2.84`) |
  | `ram` | Int / Number | Общий объём оперативной памяти устройства в GB (например, `8`) |
  | `processor_name` | String | Модель процессора / SoC (например, `SM8450`, `gki`) |

#### 3. Пульс активности (`heartbeat`)
- **Триггер:** Отправляется через 30 секунд после перехода приложения на передний план (foreground) и далее каждые 30 секунд непрерывно, пока приложение активно. При уходе приложения в фон таймер сбрасывается и останавливается.
- **Параметры:** без параметров (`{}`).

## Статический анализ (detekt)

В проекте настроен [detekt](https://detekt.dev/) — статический анализатор для Kotlin-кода.
Проверка будет запускаться на CI и должна проходить без ошибок.

### Запуск detekt локально

```bash
./gradlew :library:detekt
```

Отчёт будет выведен в консоль. HTML-отчёт доступен по пути:

```
library/build/reports/detekt/detekt.html
```

### Baseline

Для существующих проблем используется файл `library/detekt-baseline.xml`.
Это позволяет не блокировать CI из-за ошибок на момент добавления, но при этом проверять весь новый код.

**После исправления ошибок из baseline** необходимо перегенерировать его, чтобы исправленные проблемы
больше не игнорировались:

```bash
./gradlew :library:detektBaseline
```

После выполнения команды нужно закоммитить обновлённый `library/detekt-baseline.xml`.

### Конфигурация

Правила detekt описаны в файле `config/detekt/detekt.yml`. При необходимости можно изменить
настройки правил или отключить/включить конкретные проверки. За основу взяты правила из androidnative проекта, без лишних зависимостей

## FAQ

- **Можно ли вызывать методы c разных потоков?**  
  Да, все публичные методы WBAnalytics2 реализованы потокобезопасно.
- **Как указать apiKey?**  
  Через параметр конструктора или DI.
- **Как добавить пользовательский токен?**  
  Используйте `setCommonParameter("user_token", "TOKEN")`.
- **Что если нет сети?**  
  События сохраняются и будут отправлены при появлении сети.
- **Как завершить сбор событий?**  
  Вызовите `finish()`. После этого возобновить процесс невозможно.

# WB Attribution Tracker

Входит в состав библиотеки, начиная с 1.0.12

## Подключение библиотеки

Аналогично [подключению wb analytics client](#подключение-библиотеки)

## Использование библиотеки

### Создание экземпляра

```kotlin
WBAttributionTracker.Factory.create(
    context = context, // контекст приложения
    withSystemLogs = BuildConfig.DEBUG, // отправлять ли системные логи
    systemLogsTag = "WBAttribution", // тэг, по которому отправляются логи
)
```

### Проверка атрибуции

```kotlin
attributionTracker.checkAttribution(
    analytics = analytics, // экземпляр аналитики для логирования события "app_install"
    onResult = { data: AttributionData? -> // вызывается один раз с данными атрибуции или без них, если не было перехода в приложение с рекламной ссылки определённого типа
        val link = data?.link
        if (link != null) {
            TODO("handle deeplink here")
        }
    }
)
```