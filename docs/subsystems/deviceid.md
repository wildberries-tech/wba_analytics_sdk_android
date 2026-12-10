---
title: Device ID
covers:
  - deviceid/src/main/java/ru/wildberries/pub/analytics/device/
  - deviceid/build.gradle.kts
  - deviceid/consumer-rules.pro
tests:
  - deviceid/src/test/java/ru/wildberries/pub/analytics/device/
verified: a89b4e5 2026-12-09
---

# Device ID

TL;DR: `:deviceid` — отдельный артефакт `ru.wildberries.pub:analytics-deviceid`, отдающий стабильный
device id из `SharedPreferences` (`ru.wildberries.pub.analytics.prefs`, ключ `randomDeviceId`).
Публичная поверхность — `DeviceId`, `WBDeviceInfoProvider` и top-level фабрика `WBDeviceInfoProvider(context)`,
возвращающая процессный синглтон. `:library` зависит от неё через `api`, `:splitter` — через `implementation`.
Модуль не имеет runtime-зависимостей: `androidx.annotation` подключён только как `compileOnly`
(для `@RestrictTo`), `:library` он не импортирует.

## Где в коде

Пути — от `deviceid/src/main/java/ru/wildberries/pub/analytics/device/`.

- `DeviceId.kt` → `DeviceId`
- `DeviceId.kt` → `deviceIdFrom`
- `WBDeviceInfoProvider.kt` → `WBDeviceInfoProvider`
- `WBDeviceInfoProviderFactory.kt` → `WBDeviceInfoProvider`
- `WBDeviceInfoProviderFactory.kt` → `DeviceIdProviderSingleton`
- `WBDeviceInfoProviderImpl.kt` → `WBDeviceInfoProviderImpl`
- `RandomIdGenerator.kt` → `IdGenerator`
- `RandomIdGenerator.kt` → `RandomIdGenerator`

`WBDeviceInfoProviderImpl`, `DeviceIdProviderSingleton` — `internal`; наружу видны `DeviceId`,
интерфейс `WBDeviceInfoProvider` и фабрика с тем же именем.

- `IdGenerator`/`RandomIdGenerator` — внутренний контракт для UUID (`@RestrictTo(LIBRARY_GROUP)`),
  используется `:library`; не публичная поверхность.

## Как работает

1. Первый вызов `WBDeviceInfoProvider(context)` создаёт `WBDeviceInfoProviderImpl(context.applicationContext)`,
   последующие возвращают тот же экземпляр через `DeviceIdProviderSingleton` (синглтон на процесс).
2. `WBDeviceInfoProviderImpl` читает UUID-строку из `SharedPreferences` `ru.wildberries.pub.analytics.prefs`
   по ключу `randomDeviceId`.
3. UUID есть: `DeviceId.id` = беззнаковое десятичное `UUID.getLeastSignificantBits` (`deviceIdFrom`),
   `isUserNew = false`.
4. UUID нет: `RandomIdGenerator` генерирует UUID, строка сохраняется, `DeviceId.id` считается
   так же, `isUserNew = true` до конца процесса.
5. Других операций ввода-вывода и разрешений нет: только чтение/запись `SharedPreferences`.

`SharedPreferences`, ключ `randomDeviceId` и алгоритм `deviceIdFrom` заморожены: обновление SDK
id не перегенерирует. Новый id появляется только при чистой установке (очистка данных приложения).

## Инварианты

- Один `WBDeviceInfoProvider` на процесс; все потребители видят один и тот же ответ `isUserNew()`.
  Тест: нет (синглтон-холдер без состояния).
- `DeviceId.id` — беззнаковое десятичное представление младших 64 бит UUID; старшие биты и variant
  не влияют. Тест: `DeviceIdDerivationTest`.
- Отрицательный `leastSignificantBits` читается как беззнаковый (`-1L` -> `18446744073709551615`).
  Тест: `DeviceIdDerivationTest`.
- `isUserNew` — `true` весь первый процесс после установки.
- `DeviceId`/`WBDeviceInfoProvider` FQN — часть ABI `:library`; они не переименовываются.

## Ловушки

- `IdGenerator`/`RandomIdGenerator` — единственная реализация UUID в SDK; `:library` импортирует её
  из `:deviceid`. Алгоритм заморожен (SPEC-ANDR-122465 A4): смена меняет id новых установок.
- `DeviceId` — короткий десятичный id, не UUID. Сырой UUID лежит только в `SharedPreferences`.
- `WBDeviceInfoProviderImpl` нельзя импортировать снаружи: для проверки `isUserNew` и первого открытия
  используется фабрика; `FeatureInitializer` в `:library` резолвит синглтон синхронно до фонового старта.
- `DeviceId` объявлен как `@JvmInline value class`, поэтому `DeviceId` и фабрика `WBDeviceInfoProvider`
  дают один FQN для типа и вызова: достаточно одного импорта.
- Consumer rules модуля хранят публичные FQN; дубли правил из `analytics` и `splitter` R8 мёржит идемпотентно.

## Как менять

1. Публичная поверхность — только `DeviceId`, `WBDeviceInfoProvider`, `WBDeviceInfoProvider(context)`;
   новые публичные типы требуют `-keep` в `deviceid/consumer-rules.pro` и явных модификаторов
   (`-Xexplicit-api=strict`).
2. Алгоритм, имя `SharedPreferences` и ключ `randomDeviceId` заморожены: смена ломает id существующих установок.
3. Версия и публикация — `deviceid/build.gradle.kts`: тег `deviceid-<semver>` на CI, локально
   `wb.deviceid.version` (`1.0.0`).
4. Модуль не должен зависеть от `:library`, Room, OkHttp, корутин или serialization; единственная
   внешняя зависимость — `compileOnly` `androidx.annotation` (не публикуется в POM).

## Публикация

- Координаты: `ru.wildberries.pub:analytics-deviceid`, версия `1.0.0` — единственная публикация.
- Версия: Gradle-свойство `wb.deviceid.version`; публикация — `:deviceid:publishReleasePublicationToPublicRepository`
  в `library/releases` ([release.md](../ops/release.md)).
- Модуль публикуется отдельно от `analytics` и `splitter`; их релизы версию `deviceid` не поднимают.
- Опубликованная версия immutable: не перезаписывайте каталог версии. Любое изменение модуля — новый
  `deviceid-<x.y.z>` отдельным ревью.
- `:library` объявляет зависимость как `api` (compile scope в POM); `:splitter` — `implementation`
  (runtime scope). Одна версия `1.0.0` в обоих POM даёт один модуль на classpath.

## См. также

- [metadata.md](metadata.md) — `device_id`/`is_new_user` в `meta`.
- [splitter.md](splitter.md) — `userId = null` -> device id.
- [public-api.md](public-api.md) · [release.md](../ops/release.md)
