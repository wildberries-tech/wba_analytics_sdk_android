# WB Analytics 2 Android Client
[![ru](https://img.shields.io/badge/lang-ru-green.svg)](https://github.com/wildberries-tech/wba_analytics_sdk_android/blob/develop/README.md)
[![version](https://img.shields.io/badge/version-1.0.67-blue.svg)](./library/releases/ru/wildberries/pub/analytics/1.0.67)

Android client library for Wildberries analytics.

## Adding the Library

You can integrate the library using the GitHub Maven repository or directly via an AAR file.

### Option 1: Via Maven Repository (Recommended)

Add the repository to `settings.gradle.kts`:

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

Add the dependency to your module's `build.gradle.kts`:

```kotlin
dependencies {
    implementation("ru.wildberries.pub:analytics:1.0.67")
}
```

### Option 2: Direct AAR Integration

Download the `.aar` file directly from the repository:
- [Latest Release 1.0.67](library/releases/ru/wildberries/pub/analytics/1.0.67)
- [Version Archive](library/releases/ru/wildberries/pub/analytics)

Place the file into your `app/libs/` directory and configure your dependency:

```kotlin
dependencies {
    implementation(files("libs/analytics-1.0.67.aar"))
}
```

## Splitter SDK (`ru.wildberries.pub:splitter`)

A/B experiments are shipped as a separate artifact, `ru.wildberries.pub:splitter`, with its own
version. It is published to the same Maven repository as `analytics`, so the repository setup from
"Adding the Library" above applies to it as well. Then add the dependency:

```kotlin
dependencies {
    implementation("ru.wildberries.pub:splitter:1.0.0")
}
```

`splitter` and `analytics` can coexist in one build: their namespaces differ, the AARs ship no
resources, their Android components do not overlap, and the shared
`ru.wildberries.pub:analytics-deviceid` and OkHttp 4.12 are resolved to a single version by Gradle. If only `splitter` is used,
`analytics-deviceid` arrives transitively — no separate dependency is needed.

The local version comes from the `wb.splitter.version` property (currently `1.0.0`). Publishing is done
by `:splitter:publishReleasePublicationToPublicRepository` into `library/releases`.
Details: [docs/subsystems/splitter.md](docs/subsystems/splitter.md).

Only HTTP API v2 is supported: `GET /v2/result` with a single `X-API-KEY`. `fetchUrl` is required
(a full URL with the `/v2/result` path). The top-level `WBSplitter(...)` throws
`SplitterConfigException` (an `IllegalArgumentException` subtype) synchronously with a `ConfigError`
code: `API_KEY_BLANK`, `API_KEY_UNSAFE`, `USER_ID_BLANK`, `USER_ID_UNSAFE`, `WB_USER_ID_UNSAFE`,
`APP_VERSION_UNSAFE`, `FETCH_URL_INVALID`, `FETCH_URL_WRONG_PATH`; the message never contains field
values. There is no default environment: two services mean two instances.

`apiKey` is a single key sent verbatim; `userId` maps to `X-USER-ID` and is optional (`null` -> the
shared device id, an explicit empty string -> `USER_ID_BLANK`); `wbUserId` maps to `X-WB-USER-ID` +
`X-USERID` (both or neither); `appVersion` is `X-APP-VERSION` verbatim. `SITE-LOCALE` is
`Locale.getDefault().language` in lowercase (`ru`) — a language, not a country; `X-CLIENT-ID` and
`Wb-AppVersion` are not sent.

`requestPropertiesFetch(): Long` starts a background fetch; it does not wait and never throws. A fresh
cache (TTL 1 hour) skips the network. It returns the `attempt` id: a concurrent call for the same
identity joins the in-flight attempt and returns the same id; a new fetch gets the next `attempt`
(starting at 1, monotonic). `observeFetchState(): StateFlow<SplitterFetchState>` emits `Idle` /
`Loading(attempt)` / `Done(attempt, result)`, where `result` is `Success(refreshed = true)` (200/204),
`SkippedFreshCache` (TTL) or `Failure(Unauthorized|Http(code)|InvalidResponse|Network)`. `.value` is
available without subscribing, and the `attempt` in the value keeps repeated identical outcomes
distinct. Room is the single source of truth: `get*`/`observe*` read it directly and an instance is
immutable (`config` is fixed at creation).

```kotlin
val sharedPool = OkHttpClient().connectionPool           // one pool per app
val splitter = WBSplitter(
    context = context,
    config = WBSplitterConfig(
        apiKey = "key_a",                              // X-API-KEY, exactly one key
        fetchUrl = "https://splitter.wb.ru/v2/result", // production by default
        userId = "user-123",                           // X-USER-ID; null -> device id
        wbUserId = wbUserId,                           // X-WB-USER-ID + X-USERID (optional)
        appVersion = "7.4.8000",                       // X-APP-VERSION (optional)
    ),
    withSystemLogs = true,
    connectionPool = sharedPool,                       // optional; null -> SDK-owned pool
)

val value = splitter.getProperty("type", "key")       // raw string
val attempt = splitter.requestPropertiesFetch()        // shared attempt id; result via observe*
splitter.observeFetchState().collect { state -> render(state) }
```

`WBSplitter(...)` fetches when Room has no answer newer than 1 hour. `connectionPool` is host-owned
(the SDK never closes or mutates it; `null` means a private `ConnectionPool(0, 1, NANOSECONDS)`);
timeouts are always SDK timeouts: 40/15/15 s (connect/read/write). Changing `userId`/environment
means a new `WBSplitter(...)`; two instances of one identity share one request and one cache.

Requirements: `minSdk` >= 23 and OkHttp 4.12 via `api`; the device id arrives transitively from
`ru.wildberries.pub:analytics-deviceid`. See [docs/subsystems/splitter.md](docs/subsystems/splitter.md)
for the full contract.

## Device ID (`ru.wildberries.pub:analytics-deviceid`)

The stable device identifier is a separate artifact with its own version:

```kotlin
dependencies {
    implementation("ru.wildberries.pub:analytics-deviceid:1.0.0")
}
```

The local version comes from `wb.deviceid.version`; publishing is done by
`:deviceid:publishReleasePublicationToPublicRepository` into `library/releases`. Publish it first:
`analytics` and `splitter` POMs depend on it. `analytics` exposes it transitively (`api`, compile
scope) and `splitter` uses `implementation` (runtime scope), so splitter-only hosts need no extra
dependency.

Public surface: `DeviceId`, the `WBDeviceInfoProvider` interface and the top-level factory
`WBDeviceInfoProvider(context)` (a process-wide singleton). The id is stored in `SharedPreferences`
`ru.wildberries.pub.analytics.prefs` (key `randomDeviceId`) and stays stable for existing installs;
`isUserNew` is `true` for the whole first process after installation. Details:
[docs/subsystems/deviceid.md](docs/subsystems/deviceid.md).

## Using the Library

### Getting an Instance

Usually, an instance of `WBAnalytics2` is provided via DI (e.g., Hilt/Dagger):

```kotlin
@Inject
lateinit var analytics: WBAnalytics2
```

Or you can create it manually:

```kotlin
val analytics = WBAnalytics2(
    context = context,
    apiUrlProvider = { "https://a.wb.ru/m/batch" }, // URL for sending events
    apiKey = "YOUR_API_KEY",                        // Your API key
    isCollectionEnabled = true                      // Enable/disable event collection
)
```

In real projects, DI and providers are often used, where parameters can be substituted dynamically, for example:

```kotlin
return WBAnalytics2(
    context = context,
    apiUrlProvider = { infraLocalizationUrlOverride.overrideIfNeeded(DEFAULT_PROD_URL) },
    apiKey = "YOUR_API_KEY",
    isCollectionEnabled = true,
)
```

- `apiUrlProvider` — function returning the URL for sending analytics (usually
  `"https://a.wb.ru/m/batch"`).
- `apiKey` — API key for authentication in the analytics service.
- `enableAutomaticEvents: Boolean` — enable (`true`) for automatic tracking of installations, application launches, and active time. If your product is a library for integration, keep `false`. Defaults to `false`.
- `isCollectionEnabled` — flag that controls whether event processing is enabled by default (can be changed at runtime).
- `requiredCommonParameters: Set<String>` — keys of common parameters without which events should not be sent (see [Required Common Parameters](#required-common-parameters)). Defaults to empty.
- `fallbackApiUrl: String?` — fallback destination URL for events. Defaults to `null`.

### Fallback Domain

When `fallbackApiUrl` is configured, the SDK switches event routing to the fallback endpoint until process restart after 3 consecutive failures to deliver a batch while active internet connectivity is verified.

```kotlin
val analytics = WBAnalytics2(
    context = context,
    apiUrlProvider = { "https://a.wb.ru/m/batch" },
    fallbackApiUrl = "https://afb.wb.ru/m/batch",
    apiKey = "YOUR_API_KEY",
    isCollectionEnabled = true,
)
```

## Analytics Configuration (WBA2Config)

The current version uses the standard configuration `WBA2Config.Default`, whose parameters are optimized for library operation.  
In the future, it will be possible to configure these externally.

### Default values (WBA2Config.Default):

- **delays: SendingDelays**
    - `delayBetweenBatches = 2 seconds` — delay between sending event batches.
    - `delayBetweenOperations = 10 seconds` — delay after one complete send operation from DB.
    - `initialDelay = 2 seconds` — initial delay before starting sending.

- **batching: BatchingConfig**
    - `maxEventsInBatch = 200` — maximum number of events in one batch.
    - `maxBatchSizeInBites = 1_048_576` (1 MB) — maximum batch size in bytes (if an event is larger, it will be sent separately).

- **maxEventsInCache = 10,000** — maximum number of events stored in local cache (DB).

- **retryPolicy: RetryPolicy.Exponential**
    - `attempts = 10` — number of attempts.
    - `base = 1.5` — exponential base for retry delays.
    - `additional = 2.5` — additional delay.
    - Minimum delay: 4 sec, maximum: ~60 sec, total retry duration: ~115 sec.

- **transport: HttpTransport** — sending events via HTTP using OkHttp.

> ⚠️ In the future, these parameters will be configurable via external interface or DI.

### Event Logging

#### Simple Event

```kotlin
analytics.logEvent("screen_open", mapOf("screen" to "Main"))
```

#### Complex Event (e.g., purchase)

> **Note:**  
> [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) is used for serializing complex parameters and building JSON structures.  
> It is already included in WBAnalytics2 dependencies, but if you create your own structures, ensure it’s available in your project.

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
                    put("name", "Socks")
                    put("category", "Clothing")
                    put("brand", "Wildberries")
                    put("variant", "Black")
                    put("price", 1234)
                    put("quantity", 3)
                })
            }
        }
    )
)
```

#### Setting Common Parameters

```kotlin
analytics.setCommonParameter("client_id", "123")
analytics.setCommonParameters(mapOf("user_id" to "456", "app_version" to "1.2.3"))

// typed values are serialized into event JSON as number/boolean rather than string
analytics.setCommonParameter("vpn_status", 1)
analytics.setCommonParameter("is_authorized", true)

// remove a parameter of any type
analytics.setCommonParameter("vpn_status", null)
```

#### Required Common Parameters

Common parameters are merged into an event at the moment of `logEvent`. If the application sets them asynchronously (for example, `client_id` is read from a database), the earliest events — pushes received when the application is closed, automatic SDK events — could be sent without them. To prevent this, list those keys when initializing the instance:

```kotlin
val analytics = WBAnalytics2(
    context = context,
    apiKey = "YOUR_API_KEY",
    enableAutomaticEvents = true,
    requiredCommonParameters = setOf("client_id", "lang", "country"),
)
```

The SDK will hold event processing until each of the keys has been set at least once via `setCommonParameter` / `setCommonParameters` (setting a `null` value also counts as setting — this is how anonymous users can be marked), after which missing common parameters will be added to the accumulated events. The wait is one-time and bounded by `REQUIRED_COMMON_PARAMETERS_TIMEOUT` (5 seconds): if a key is not set before timeout, a warning is logged, events proceed as-is, and subsequent events are processed without delay.

Priorities do not change: explicit event parameters and common parameters already known at `logEvent` time take precedence — only missing keys are appended.

#### Custom HTTP Headers (e.g., Anti-bot Token)

```kotlin
import okhttp3.Headers

analytics.setCustomHeader("X-Wbaas-Token", token)
// or several at once:
analytics.setCustomHeaders(
    Headers.Builder()
        .add("X-Wbaas-Token", token)
        .build()
)
```

To remove a header, pass `null`:

```kotlin
analytics.setCustomHeader("X-Wbaas-Token", null)
```

#### Event Enrichment (EventEnricher)

If you need to dynamically add common fields to every event (e.g., experiment flags), register an enricher:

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

An enricher cannot overwrite existing event parameters — it can only add missing ones.

#### Enable/Disable Event Collection

```kotlin
analytics.isCollectionEnabled = false // or true
```

#### Finish Analytics Permanently

```kotlin
analytics.finish()
```

### Logging and Diagnostics

The SDK reports failures and losses through `WBAnalytics2Logger`. `LogLevel` values (increasing
verbosity): `OFF` → `FATAL` → `ERROR` → `WARN` → `INFO` → `DEBUG` — the same set as Molly, mapped 1:1.
The channel matrix, level resolution and FATAL mechanics are described in
[diagnostics](docs/subsystems/diagnostics.md#уровни-логирования).

The built-in logger writes to Logcat with the `WBA2` tag: in debug builds it is always `DEBUG`; in
release the level comes from `log.tag.WBA2` without rebuilding (no property means `INFO`; `S`/`SUPPRESS`
is the only way to get `OFF`). There is no level above `DEBUG`: `V`/`VERBOSE` resolves to `DEBUG`.

```bash
adb shell setprop log.tag.WBA2 DEBUG   # verbose log, including event JSON
adb shell setprop log.tag.WBA2 WARN    # warnings and above, no JSON
adb shell setprop log.tag.WBA2 ASSERT  # data losses only (FATAL)
adb shell setprop log.tag.WBA2 S       # silent (release only: debug builds are always DEBUG)
```

`F`/`ASSERT` is the practical threshold for losses: FATAL goes through `Log.println(Log.ASSERT, …)`
(logcat prefix `F/`) and the stacktrace is embedded in the message text.

A custom logger is set via `wbAnalytics2CustomLogger`; the SDK checks the level before every call:

```kotlin
wbAnalytics2CustomLogger = object : WBAnalytics2Logger {
    override val logStrategy: LogStrategy = LogStrategy(LogLevel.WARN)
    override fun logDebug(message: String) { Log.d("AppLogger", message) }
    override fun logWarn(message: String) { Log.w("AppLogger", message) }
    override fun logError(e: Error, details: Map<String, String>) { Log.e("AppLogger", "$details", e) }
    override fun logException(e: Exception) { Log.w("AppLogger", e) }
    // logInfo/logFatal are default methods: without overriding, logInfo is silent and logFatal delegates to logError.
}
```

The only decision point is `logStrategy: LogStrategy` (a `fun interface` with `isLoggable(level)`);
`logLevel` is derived from it, so overriding `logStrategy` is enough. `LogStrategy(level)` is a fixed
threshold and `LogStrategy { level }` is evaluated per decision. Lazy `logX { }` overloads are
`internal` and not part of the public API: gate expensive messages manually with
`if (logStrategy.isLoggable(level))`. Channels are described in
[public-api](docs/subsystems/public-api.md#как-работает).

Source-compatibility notes when updating the SDK (binary compatibility is preserved):

- A future `LogLevel` constant would break a host with an exhaustive `when (logLevel)` without `else`;
  a 1.0.x host cannot have such a `when`, so this is a forward-looking rule.
- Overriding the deprecated `isEnabled` produces a compiler warning; with `allWarningsAsErrors`/`-Werror`
  the build fails. Migrate to `logStrategy`.
- Legacy `isEnabled` semantics match 1.0.x: `true` logs everything unconditionally (ignoring
  `log.tag.WBA2`), `false` disables logging completely. A host with `isEnabled = true` keeps receiving
  all channel calls.

### Loss Diagnostics

Failures and losses arrive through the regular `WBAnalytics2Logger` methods (no new methods to
implement): FATAL — `logFatal(e, details)` (confirmed loss), ERROR — `logError(e, details)`
(`e.message` starts with `[wba_*]`), WARN — a single `logWarn(message)` line
(`[wba_send_failed] … code=500, attempts=10, …`). Every record carries `sdk_version`, and a record is
delivered only if `logLevel` reaches its level. The marker catalogue (when and which attributes) is in
[diagnostics](docs/subsystems/diagnostics.md#каталог-маркеров).

| Marker | Level |
|---|---|
| `wba_queue_eviction`, `wba_insert_failed` | FATAL |
| `wba_endpoint_fallback` | ERROR |
| `wba_send_failed`, `wba_send_loop_restarted` | WARN |

The queue is cleaned after every batch send attempt, so with a healthy server events that were sent are
not dropped. Send failures are not duplicated into `logException` per attempt — one `wba_send_failed`
per batch outcome.

### Parameter Description

- **name** — event name (1–40 characters).
- **parameters** — map of parameters (key = string, value = string or serializable object).
- For complex events, use `JsonObject` serialization.
- Nested structures are supported (see purchase example).

### Real Code Examples

- Screen open:  
  `analytics.logEvent("Lottery_V", mapOf("name" to "Lottery", "circulation" to "123"))`
- Purchase:  
  (see example above)
- Banner click:  
  `analytics.logEvent("Banner_T", mapOf("banner_id" to "789", "location" to "main"))`

### Transition Attribution Events

> [!IMPORTANT]
> The events below are **mandatory for correct user transition attribution** into the app.

#### 1. Open via Dynamic Link / Deeplink (`dynamic_link_app_open`)

Sent when the application is opened via a dynamic link or intercepted deep link.

| Parameter | Type | Description |
| --- | --- | --- |
| `link` | String | URL used to open the application |
| `referrerURL` | String | Referrer URL of the link that opened the app (optional) |

Example:
```kotlin
analytics.logEvent(
    "dynamic_link_app_open",
    mapOf(
        "link" to "https://wb.ru/product/12345",
        "referrerURL" to "https://yandex.ru"
    )
)

// Or via extension function:
analytics.logDeepLink(uri = intent.data, referrerUrl = referrerUri?.toString())
```

#### 2. Open via Push Notification (`dynamic_push_app_open`)

Sent when the application is opened by clicking a push notification.

| Parameter | Type | Description |
| --- | --- | --- |
| `link` | String | Push URL path (deeplink / URL) |
| `push` | String | Push notification text or title |

Example:
```kotlin
analytics.logEvent(
    "dynamic_push_app_open",
    mapOf(
        "link" to "https://wb.ru/promo/sale",
        "push" to "Discounts up to 70% on everything!"
    )
)

// Or via extension function:
analytics.logPushOpen(link = pushUrl, push = pushText)
```

### Automatic System Events

> **enableAutomaticEvents** — enables sending automatic events (default is `false`).  
> If you want to send automatic events, set this flag to `true`.  
> If your product will be integrated into another product, keep it `false` to avoid interference.  
> In the `meta` object of each batch, the `enable_automatic_events` key is sent with `true` or `false`.

The SDK automatically collects and sends core system lifecycle events for each initialized analytics instance:

#### 1. First App Launch (`first_open`)
- **Trigger:** Sent automatically once upon the very first launch of the application on the device.
- **Parameters:** No parameters (`{}`).

#### 2. Application Start (`application_start`)
- **Trigger:** Sent automatically when an analytics instance is initialized.
- **Parameters:**
  | Parameter | Type | Description |
  | --- | --- | --- |
  | `start_location` | String | Start location: `"foreground"` (started with active screen) or `"background"` (background start, push service, etc.) |
  | `cpu` | Double / Number | Maximum CPU clock frequency in GHz (e.g., `2.84`) |
  | `ram` | Int / Number | Total device RAM in GB (e.g., `8`) |
  | `processor_name` | String | Processor / SoC model (e.g., `SM8450`, `gki`) |

#### 3. Heartbeat (`heartbeat`)
- **Trigger:** Sent 30 seconds after the app enters the foreground, and every 30 seconds continuously while the app is active. The timer resets and stops when the app goes into the background.
- **Parameters:** No parameters (`{}`).

## FAQ

- **Can I call methods from different threads?**  
  Yes, all WBAnalytics2 public methods are thread-safe.
- **How to specify apiKey?**  
  Via constructor parameter or DI.
- **How to add a custom token?**  
  Use `setCommonParameter("user_token", "TOKEN")`.
- **What if there is no network?**  
  Events are stored and sent once the network is available.
- **How to stop event collection?**  
  Call `finish()`. After that, the process cannot be resumed.

# WB Attribution Tracker

Part of the library starting from version 1.0.12.

## Adding the Library

Same as [adding the wb analytics client](#adding-the-library).

## Using the Library

### Creating an Instance

```kotlin
WBAttributionTracker.Factory.create(
    context = context, // application context
    withSystemLogs = BuildConfig.DEBUG, // whether to send system logs
    systemLogsTag = "WBAttribution", // log tag
)
```

### Checking Attribution

```kotlin
attributionTracker.checkAttribution(
    analytics = analytics, // analytics instance for logging "app_install"
    onResult = { data: AttributionData? -> // called once with attribution data or null if no matching ad link
        val link = data?.link
        if (link != null) {
            TODO("handle deeplink here")
        }
    }
)
```