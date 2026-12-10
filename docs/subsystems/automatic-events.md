---
title: Automatic events
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/automatic/
  - library/src/main/java/ru/wildberries/pub/analytics/util/ProcessForegroundData.kt
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/automatic/
verified: dfbc1c3 2026-10-22
---

# Automatic events

TL;DR: при `enableAutomaticEvents = true` экземпляр `WBAnalytics2` сам шлёт `first_open`, `application_start`
и `heartbeat`. Включённость отражается в `meta.enable_automatic_events`, её хранит `AutomaticEventsApiKeyRegistry`.
Для библиотек-интеграций флаг должен быть `false` (по умолчанию в перегрузках без флага тоже `false`).

## Где в коде

- `automatic/AutomaticEventsStrategy.kt` → `AutomaticEventsStrategy.Track`
- `automatic/AutomaticEventsStrategy.kt` → `AutomaticEventsStrategy.DoNotTrack`
- `automatic/AutomaticEventsTracker.kt` → `AutomaticEventsTrackerImpl`
- `automatic/AutomaticEventsApiKeyRegistry.kt` → `AutomaticEventsApiKeyRegistryImpl`
- `util/ProcessForegroundData.kt` → `ProcessForegroundDataProvider.processForegroundData`

Пути — от `library/src/main/java/ru/wildberries/pub/analytics/`.

## Как работает

1. Фабрика `WBAnalytics2(...)` (`Util.kt`) выбирает стратегию: `Track` при флаге, иначе `DoNotTrack`.
2. `WBAnalytics2Impl` в `init` вызывает `AutomaticEventsStrategy.start`; `Track` регистрирует `apiKey` в реестре и запускает трекер.
3. Реестр — счётчик ссылок на `apiKey`: `register` увеличивает, `unregister` уменьшает и удаляет ключ на нуле; `isEnabled` = ключ присутствует.
4. `MetadataCollector.collect` пишет `isEnabled(apiKey)` в `enable_automatic_events` каждого батча ([metadata.md](metadata.md)).
5. `first_open` — один раз при `start`, если `WBDeviceInfoProvider.isUserNew()`; параметров нет.
6. `application_start` — на каждую эмиссию `processForegroundData` с `isInForeground`. Параметры: `start_location`, `cpu`, `ram`, `processor_name` (последний — если известен).
7. `start_location`: первая эмиссия трекера — `foreground`, все следующие — `background`.
8. `heartbeat` — при переходе в foreground запускается цикл «`delay(HEARTBEAT_INTERVAL_MS)` → `logEvent`»; при уходе в фон цикл отменяется. Первый `heartbeat` — через интервал после выхода на передний план, не сразу.
9. `stop` (из `WBAnalytics2Impl.finish`) отменяет heartbeat и снимает регистрацию; остальные подписки трекера живут в scope экземпляра и закрываются вместе с ним.

Железо для `application_start` берёт `DeviceHardwareInfoProviderImpl` (`cpuFreqGhz`, `totalRamGb`, `processorName` — `lazy`; при ошибке чтения `0.0` / `0`).

## Инварианты

- Интервал heartbeat задан `HEARTBEAT_INTERVAL_MS` (30 с) (тест отсутствует).
- Реестр считает экземпляры одного `apiKey`: ключ остаётся включённым, пока жив хотя бы один. Тест: `AutomaticEventsApiKeyRegistryTest`.
- `Track.start` регистрирует ключ и запускает трекер ровно один раз, `stop` останавливает трекер и снимает регистрацию. Тест: `AutomaticEventsStrategyTest`.
- `DoNotTrack` ничего не регистрирует и не логирует. Тест: `AutomaticEventsStrategyTest`.

## Ловушки

- Значения `start_location` описывают порядок эмиссий трекера, а не фактическое состояние процесса при старте: фоновый запуск (push-сервис) даст первую `foreground`-эмиссию только при выходе на передний план. README описывает `background` как «фоновый старт»; код этого не проверяет (тест отсутствует).
- `first_open` привязан к процессу: пока он жив, `isUserNew` остаётся `true`, поэтому каждый новый экземпляр с включёнными автособытиями в этом процессе отправит `first_open`.
- Автособытия проходят через те же `logEvent`, enrichers и гейт обязательных параметров ([common-params-gate.md](common-params-gate.md)), что и обычные.

## Как менять

1. Новое автособытие — в `AutomaticEventsTrackerImpl` по образцу `logApplicationStart`: константы имени и параметров внизу в `companion`.
2. Новое поле железа — в `DeviceHardwareInfoProvider` и реализацию, чтение защитить `try/catch` с безопасным значением.
3. Менять семантику `enable_automatic_events` вместе с реестром и документацией для интеграторов (README).

## См. также

- [metadata.md](metadata.md) · [public-api.md](public-api.md) · [Потоки](../architecture/threading.md)
