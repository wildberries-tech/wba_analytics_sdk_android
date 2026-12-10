---
title: Enrichment
covers:
  - library/src/main/java/ru/wildberries/pub/analytics/EventEnricher.kt
  - library/src/main/java/ru/wildberries/pub/analytics/EventEnricherRegistry.kt
  - library/src/main/java/ru/wildberries/pub/analytics/EventEnricherRegistryImpl.kt
  - library/src/main/java/ru/wildberries/pub/analytics/AnalyticsField.kt
  - library/src/main/java/ru/wildberries/pub/analytics/WBAnalytics2Impl.kt
tests:
  - library/src/test/java/ru/wildberries/pub/analytics/EventEnricherRegistryImplTest.kt
  - library/src/test/java/ru/wildberries/pub/analytics/WBAnalytics2EnrichmentTest.kt
verified: 2f4df5b 2026-10-22
---

# Enrichment

TL;DR: хост регистрирует `EventEnricher` через `WBAnalytics2.addEventEnricher`; в consumer-корутине, перед
записью в БД, каждый enricher может вернуть список `AnalyticsField` для добавления. Существующие ключи
не перезаписываются, при совпадении ключей побеждает первый. Решение — [ADR 0002](../decisions/0002-event-enricher.md).

## Где в коде

Пути — от `library/src/main/java/ru/wildberries/pub/analytics/`.

- `EventEnricher.kt` → `EventEnricher.enrich`
- `AnalyticsField.kt` → `AnalyticsField`
- `EventEnricherRegistry.kt` → `EventEnricherRegistry`
- `EventEnricherRegistryImpl.kt` → `EventEnricherRegistryImpl.append`
- `EventEnricherRegistryImpl.kt` → `EventEnricherRegistryImpl.enrich`
- `EventEnricherRegistryImpl.kt` → `EventEnricherRegistryImpl.clear`
- `WBAnalytics2Impl.kt` → `WBAnalytics2Impl.addEventEnricher`

## Как работает

1. `addEventEnricher` делегирует в `EventEnricherRegistry.append`: добавление в persistent-список через `AtomicReference` (lock-free).
2. Enricher можно зарегистрировать в любой момент, в том числе после первых событий; применяется к событиям, ещё не дошедшим до consumer'а.
3. `logEvent` обогащение не выполняет: на потоке вызова идёт только слияние общих параметров и `trySend`.
4. Consumer (после [common-params-gate.md](common-params-gate.md)) вызывает `enrich(name, fillMissingCommonParameters(extras))`: enricher видит событие вместе с общими параметрами.
5. `enrich` берёт снимок списка; пустой — возвращает тот же экземпляр `JsonObject`.
6. Enricher'ы вызываются по порядку регистрации; каждому передаётся одно и то же исходное `parameters` (поля других enricher'ов он не видит).
7. Поле добавляется, только если ключа нет ни в исходных параметрах, ни среди уже добавленных полей.
8. Исключение enricher'а ловится, пишется `logWarn`, enricher пропускается; остальные работают.
9. Если ничего не добавлено, возвращается исходный объект; иначе новый `JsonObject` из исходных и добавленных.
10. Дальше проверка размера (`MAX_EVENT_EXTRAS_SIZE_IN_BYTES`) и запись в БД ([event-lifecycle.md](../architecture/event-lifecycle.md)).
11. `finish()` вызывает `clear()`.

Приоритет по ключу: параметры события, затем общие, затем enrichers.

## Инварианты

- Enricher не перезаписывает существующий параметр: `EventEnricherRegistryImplTest` («enricher cannot overwrite an existing parameter»).
- Первый побеждает: между enricher'ами — `EventEnricherRegistryImplTest` («on key collision between enrichers the first registered wins»); внутри списка — «within a single enricher list the first occurrence of a key wins».
- Неколлизирующие поля enricher'а добавляются, даже если часть его ключей отклонена: `EventEnricherRegistryImplTest` («only non-colliding fields of an enricher are added»).
- Исключение enricher'а не ломает остальных: `EventEnricherRegistryImplTest` («throwing enricher is logged»).
- Без enricher'ов возвращается тот же экземпляр: `EventEnricherRegistryImplTest` («no enrichers returns the same parameters instance»).
- Параллельные `append` не теряются: `EventEnricherRegistryImplTest` («concurrent append keeps every registered enricher»).
- Обогащённое событие попадает в БД, enricher после старта применяется: `WBAnalytics2EnrichmentTest`.

## Ловушки

- Enricher выполняется в consumer-корутине: долгий `suspend` задерживает запись всех следующих событий этого экземпляра ([threading.md](../architecture/threading.md)).
- Реестр общий для всех экземпляров `WBAnalytics2`: enricher действует на каждый из них ([overview.md](../architecture/overview.md)).
- Снять отдельный enricher нельзя: только `clear()` при `finish()`.
- `finish()` одного экземпляра очищает общий реестр: enrichers пропадают у всех экземпляров процесса ([overview.md](../architecture/overview.md)).
- `runEnricher` ловит `Exception`, а `CancellationException` — её наследник: отмена внутри enricher'а логируется как его сбой, а не прерывает обработку (тест отсутствует).
- Большие значения поля могут превысить лимит размера, и событие будет отброшено целиком ([public-api.md](public-api.md)).

## Как менять

1. Изменение правил слияния — в `EventEnricherRegistryImpl.enrich`, с тестом в `EventEnricherRegistryImplTest`; обновить [ADR 0002](../decisions/0002-event-enricher.md) и документацию `EventEnricher`.
2. Изменение сигнатуры `EventEnricher` ломает бинарную совместимость ([release.md](../ops/release.md)).
3. Не вызывать enricher на потоке `logEvent`.

## См. также

- [public-api.md](public-api.md), [common-params-gate.md](common-params-gate.md), [invariants.md](../architecture/invariants.md)
