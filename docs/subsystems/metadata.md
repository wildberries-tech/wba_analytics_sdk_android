---
title: Metadata
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/device/
  - deviceid/src/main/java/ru/wildberries/pub/analytics/device/
  - library/src/main/java/ru/wildberries/pub/analytics/session/
  - library/src/main/java/ru/wildberries/pub/analytics/network/
  - library/src/main/java/ru/wildberries/pub/analytics/domain/
  - library/src/main/java/ru/wildberries/pub/analytics/api/Models.kt
  - library/src/main/java/ru/wildberries/pub/analytics/util/Mapping.kt
  - library/src/main/java/ru/wildberries/pub/analytics/Util.kt
tests:
  - deviceid/src/test/java/ru/wildberries/pub/analytics/device/
  - library/src/test/java/ru/wildberries/pub/analytics/device/
  - library/src/test/java/ru/wildberries/pub/analytics/session/
  - library/src/test/java/ru/wildberries/pub/analytics/network/
verified: 85126f5 2026-12-09
---

# Metadata

TL;DR: блок `meta` батча собирает `MetadataCollector.collect` при формировании каждого батча; `session_value`
событию присваивает `SessionProviderImpl` в момент `logEvent`. Сеть описывают два независимых механизма:
`NetworkAvailabilitySource` (поток «есть ли сеть» для send loop) и `NetworkSnapshotProvider` (снимок
активной сети для резервного домена и диагностики).

## Где в коде

- `device/MetadataCollector.kt` → `MetadataCollector.collect`
- `deviceid/src/main/java/ru/wildberries/pub/analytics/device/WBDeviceInfoProviderImpl.kt` → `WBDeviceInfoProviderImpl`
- `deviceid/src/main/java/ru/wildberries/pub/analytics/device/WBDeviceInfoProviderFactory.kt` → `WBDeviceInfoProvider`
- `device/AdIdProvider.kt` → `AdIdProvider.getAdIdInfo`
- `device/WBMarketingModelProviderImpl.kt` → `WBMarketingModelProviderImpl.marketingModel`
- `device/SystemLocaleProviderImpl.kt` → `SystemLocaleProviderImpl.systemLocaleTag`
- `device/DeviceHardwareInfoProvider.kt` → `DeviceHardwareInfoProviderImpl`
- `domain/MetaInfo.kt` → `MetaInfo`
- `domain/NetworkType.kt` → `NetworkType`
- `api/Models.kt` → `Meta`
- `util/Mapping.kt` → `toServerModel`
- `Util.kt` → `osBuild`
- `session/SessionProviderImpl.kt` → `SessionProviderImpl`
- `network/NetworkAvailabilitySource.kt` → `NetworkAvailabilitySource.availabilityFlow`
- `network/NetworkSnapshotProvider.kt` → `NetworkSnapshotProviderImpl.snapshot`
- `network/NetworkSnapshot.kt` → `NetworkSnapshot.hasInternet`

Пути — от `library/src/main/java/ru/wildberries/pub/analytics/`; строки с префиксом `deviceid/` — от корня репозитория.

## Как работает

### Откуда берётся поле `meta`

`BatchRepositoryImpl` на каждый батч вызывает `MetadataCollector.collect(apiKey)` и `MetaInfo.toServerModel`
(добавляет `batch_num` = `batchesSent + 1`, см. [batching.md](batching.md)). Значения не кэшируются между батчами,
кроме разрешения экрана (`displayResolution`, `lazy`).

| Поле `meta` | Источник |
|---|---|
| `locale` | `SystemLocaleProviderImpl.systemLocaleTag`: `LocaleManager` (API 33+), иначе `Resources.getSystem()`; не зависит от локали приложения |
| `device`, `sdk_version`, `manufacturer`, `fingerprint` | поля `android.os.Build` |
| `os-build` | `osBuild` (`Util.kt`): `Build.VERSION.RELEASE`, при неудаче версия по `SDK_INT`, затем `Build.VERSION.CODENAME`, иначе `""`; разбор оставляет до 3 числовых частей по последним 2 цифрам. Тот же `osBuild` использует отпечаток в [attribution.md](attribution.md) |
| `model` | `WBMarketingModelProviderImpl.marketingModel` (системные свойства через рефлексию), при пустом — `Build.MODEL` |
| `mobile_device_type` | `phone` / `tablet` по `smallestScreenWidthDp` (порог — `MetadataCollector.TABLET_SMALLEST_SCREEN_WIDTH`) |
| `product`, `analytics_sdk_version` | константы `Android` и `1.0` в `MetadataCollector.collect` |
| `net_type` | `MetadataCollector.getNetworkType` → `NetworkType.serializedName` |
| `app_id`, `app_version` | `packageName`, `versionName` (при `null` — код версии) |
| `device_id`, `is_new_user` | `WBDeviceInfoProvider.getDeviceId` / `isUserNew` (`1` / `0`); провайдер — из артефакта `analytics-deviceid` |
| `local_time`, `tz_offset`, `timezone` | `Clock`; `tz_offset` — формат `Z` от `localTime` |
| `resolution_width`, `resolution_height` | `WindowManager`, при ошибке `Resources.getSystem()` |
| `device_ad_id`, `device_ad_id_type` | `AdIdProvider.getAdIdInfo` |
| `enable_automatic_events` | `AutomaticEventsApiKeyRegistry.isEnabled(apiKey)`, см. [automatic-events.md](automatic-events.md) |

### Идентификатор устройства

1. `WBDeviceInfoProvider(context)` из `:deviceid` — процессный синглтон; `WBDeviceInfoProviderImpl` в `init`
   читает UUID из `SharedPreferences` `ru.wildberries.pub.analytics.prefs` (ключ `randomDeviceId`).
2. UUID есть: `deviceId` — младшие 64 бита как беззнаковое число, `isUserNew = false`.
3. UUID нет: генерируется через `SecureRandomDeviceIdGenerator`, строка сохраняется, `isUserNew = true`
   до конца этого процесса.
4. `FeatureInitializer` резолвит синглтон синхронно до фонового старта, чтобы первое открытие не потерялось,
   если устройство раньше запросил `:splitter`. Детали — [deviceid.md](deviceid.md).

### Рекламный идентификатор

1. `AdIdProvider` при создании запускает `warmUp` в своём scope на `Dispatchers.IO`.
2. По очереди опрашиваются сервисы из `configs` (в `WBAnalytics2ServiceLocator`: `gaid`, затем `oaid`) через `bindService`; на каждый — `BINDER_TIMEOUT_MS`.
3. Пустой id и нулевой UUID (трекинг ограничен) считаются недоступными; результат фиксируется один раз.
4. `getAdIdInfo` ждёт результат не дольше `MAX_AD_ID_WAIT_TIMEOUT_MS`, иначе возвращает пустые `id` и `type`.

### Сессия

1. `SessionProviderImpl` при создании генерирует `session_value` — младшие 64 бита UUID.
2. Подписывается на `ProcessForegroundDataProvider.processForegroundData`; каждая эмиссия (и уход в фон тоже) заменяет значение новым.
3. `WBAnalytics2Impl.enqueueEvent` кладёт текущее значение в `EventEntity.sessionValue`; в БД оно хранится с событием.

### Две модели сети

- `NetworkAvailabilitySource.availabilityFlow` — `Flow<Boolean>` по `NetworkCallback` с capability `INTERNET`, `debounce` и `distinctUntilChanged`
  (`NETWORK_CHANGE_DEBOUNCE_MS`). Потребитель — `SendStrategyProvider` (см. [send-loop.md](send-loop.md)).
- `NetworkSnapshotProviderImpl.snapshot` — синхронный снимок активной сети: `transports` (`wifi,vpn`, `none`, `other`) и `validated`.
  `hasInternet` = `validated == true`. Нет активной сети — `validated = null`; любое исключение — `UNKNOWN_NETWORK`.
  Потребители: `EndpointRouter` ([endpoint-fallback.md](endpoint-fallback.md)) и `NetworkSnapshot.toDiagnosticAttributes`
  ([diagnostics.md](diagnostics.md)).
- `net_type` в `meta` определяется третьим способом — устаревший `activeNetworkInfo` в `MetadataCollector`.

## Инварианты

- `session_value` события фиксируется при `logEvent` и не пересчитывается позже. Тест: `SessionProviderTest` проверяет только смену значения; фиксацию в событии — (тест отсутствует).
- Новое значение сессии — на каждую эмиссию `processForegroundData`. Тест: `SessionProviderTest`.
- `hasInternet` истинно только при `validated == true`; неизвестное состояние не считается интернетом (тест отсутствует).
- Сбой регистрации `NetworkCallback` не роняет поток. Тест: `NetworkAvailabilitySourceTest`.
- `AdIdProvider` не блокирует сборку батча дольше `MAX_AD_ID_WAIT_TIMEOUT_MS` (тест отсутствует).

## Ловушки

- `processForegroundData` — `StateFlow`: подписчик получает текущее значение сразу, поэтому `session_value` пересоздаётся и при создании провайдера (тест отсутствует).
- `isUserNew` остаётся `true` весь первый процесс после установки, а не только до первого батча.
- Недоступный `AdIdProvider` не повторяет попытку: результат `warmUp` окончателен до перезапуска процесса. Первый батч сразу после старта может уйти с пустым `device_ad_id`.
- Поле `device` (`Build.DEVICE`) в KDoc `MetaInfo` помечено как копия `model`, планируемая к удалению, но источники у них разные.
- Нельзя путать `NetworkAvailabilitySource` и `NetworkSnapshot`: первый — события изменения, второй — мгновенное чтение.
- `meta.sdk_version` — API Android (`SDK_INT`); атрибут `sdk_version` маркеров — версия библиотеки ([diagnostics.md](diagnostics.md)); не путать.

## Как менять

1. Новое поле `meta`: поле в `MetaInfo`, `Meta` (`@SerialName`) и `MetaInfo.toServerModel`; значение — в `MetadataCollector.collect`.
2. Новый провайдер устройства — интерфейс + реализация в `device/` и `bind` в `WBAnalytics2ServiceLocator`.
3. Не вызывать в `collect` блокирующую работу: он идёт в пути отправки; тяжёлое — в `warmUp`-подобный фон, как у `AdIdProvider`.
4. Менять имена на проводе согласованно с сервером; модели `Meta`/`Event` — см. [batching.md](batching.md).

## См. также

- [deviceid.md](deviceid.md) · [batching.md](batching.md) · [send-loop.md](send-loop.md) · [endpoint-fallback.md](endpoint-fallback.md) · [diagnostics.md](diagnostics.md)
- [Обзор SDK](../architecture/overview.md) · [Словарь](../GLOSSARY.md)
