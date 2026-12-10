---
title: Common params gate
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/CommonParametersGate.kt
  - library/src/main/java/ru/wildberries/pub/analytics/Util.kt
  - library/src/main/java/ru/wildberries/pub/analytics/WBAnalytics2Impl.kt
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/WBAnalytics2RequiredCommonParametersTest.kt
verified: e8cda26 2026-10-22
---

# Common params gate

TL;DR: хост передаёт `requiredCommonParameters` в фабрику `WBAnalytics2(...)`; consumer событий не пишет
их в БД, пока каждый ключ не присвоен, но не дольше `REQUIRED_COMMON_PARAMETERS_TIMEOUT`. Gate открывается
один раз и навсегда. Событие не теряется: оно ждёт в канале.

## Где в коде

Пути — от `library/src/main/java/ru/wildberries/pub/analytics/`.

- `CommonParametersGate.kt` → `CommonParametersGate`
- `CommonParametersGate.kt` → `CommonParametersGate.onAssigned`
- `CommonParametersGate.kt` → `CommonParametersGate.await`
- `Util.kt` → `REQUIRED_COMMON_PARAMETERS_TIMEOUT`
- `WBAnalytics2Impl.kt` → `WBAnalytics2Impl.putCommonParameter`

## Как работает

1. Фабрика создаёт `CommonParametersGate(requiredKeys, timeout, log)`; таймаут — `REQUIRED_COMMON_PARAMETERS_TIMEOUT` (5 с).
2. Пустой `requiredKeys` — gate открыт с рождения.
3. `setCommonParameter` и `setCommonParameters` после записи вызывают `onAssigned(ключи)`; ключи копятся в `StateFlow`.
4. Consumer канала в `init` `WBAnalytics2Impl` в `onStart` вызывает `await`: пока не накрыты все `requiredKeys`,
   события лежат в unbounded-канале ([threading.md](../architecture/threading.md)).
5. По таймауту `await` пишет `logWarn` с перечнем недостающих ключей и открывает gate принудительно.
6. После открытия `onAssigned` и `await` возвращаются сразу, без работы.
7. Автособытия идут через тот же канал, поэтому тоже ждут.

## Инварианты

- Gate открывается один раз; удаление ключа после открытия его не закрывает: `WBAnalytics2RequiredCommonParametersTest` («the gate is already open and a required key is removed»).
- Присвоение `null` считается присвоением: `WBAnalytics2RequiredCommonParametersTest` («a required parameter is explicitly set to null»).
- Таймаут открывает gate, события сохраняются без недостающих ключей, пишется предупреждение: `WBAnalytics2RequiredCommonParametersTest` («the timeout passes»).
- Значение общего параметра берётся в момент `logEvent`; поздно присвоенные ключи дописываются только в отсутствующие: `WBAnalytics2RequiredCommonParametersTest` («changes between logEvent and processing»).
- Значение самого события приоритетнее общего: `WBAnalytics2RequiredCommonParametersTest` («its own value for a required key»).

## Ловушки

- Таймаут отсчитывается от первого `await`, то есть от создания экземпляра, а не от `logEvent`.
- Таймаут — публичная константа, но фабрика не принимает его параметром: изменить можно только в SDK.
- Пока gate закрыт, память канала не ограничена ([threading.md](../architecture/threading.md)); события не пишутся в БД и теряются при убийстве процесса.
- Ключи `requiredCommonParameters` проверяются по длине 1–40 (`MAX_COMMON_PARAMETER_KEY_LENGTH`); нарушение — `IllegalArgumentException` из фабрики.
- Сколько экземпляров, столько gate: каждый вызов фабрики создаёт свой.

## Как менять

1. Логику держать lock-free: `onAssigned` вызывается из любых потоков.
2. Проверка сценария «ждёт → открылся» — в `WBAnalytics2RequiredCommonParametersTest` (виртуальное время).
3. Смена таймаута не меняет сигнатуру фабрики; новый параметр — меняет ([public-api.md](public-api.md)).

## См. также

- [public-api.md](public-api.md), [event-lifecycle.md](../architecture/event-lifecycle.md), [invariants.md](../architecture/invariants.md)
