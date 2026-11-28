# JPay: фонові завдання — звіт

Завдання: 3 фонових завдання через `@Scheduled` і 3 через ShedLock, потім перевірка на 2 інстансах.
Ця частина звіту — `@Scheduled` (зробив Vitalii). ShedLock і перевірку на 2 інстансах описано в
`docs/SCHEDULING_HANDOFF.md` (робить другий учасник).

## 1. Увімкнення

`@EnableScheduling` у `ukma.jpay.scheduling.SchedulingConfig`. Усі завдання — окремий модуль Spring Modulith
`scheduling`, який звертається до БД лише через `JdbcClient`, тож не залежить від інших модулів (`ModularityTest`
проходить).

## 2. Завдання

| Клас | Тригер | Що робить |
|---|---|---|
| `PaymentReportJob` | `fixedRate` (30 с, `initialDelay` 1 хв) | логує кількість платежів за статусами |
| `StalePaymentMonitorJob` | `cron` `0 */5 * * * *` (кожні 5 хв) | рахує платежі, що застрягли в `PROCESSING` довше за поріг, і пише `WARN` |
| `AuditLogRetentionJob` | `cron` `0 0 3 * * *` (щодня о 03:00) | видаляє записи `audit_log`, старші за термін зберігання |

## 3. Налаштування (`application.properties`)

```properties
jpay.scheduling.initial-delay=PT1M
jpay.scheduling.payment-report.rate=PT30S
jpay.scheduling.stale-monitor.cron=0 */5 * * * *
jpay.scheduling.stale-monitor.threshold=PT30M
jpay.scheduling.audit-retention.cron=0 0 3 * * *
jpay.scheduling.audit-retention.max-age=P30D
```

Тривалості — ISO-8601 (`PT30S`, `PT30M`, `P30D`), розклади — Spring cron.

## 4. Тести

`src/test/java/ukma/jpay/scheduling/SchedulingJobsIT.java` (PostgreSQL через Testcontainers). Кожне завдання має
package-private метод з логікою, який тест викликає напряму (без очікування спрацювання планувальника):

| Тест | Перевіряє |
|---|---|
| `paymentReportSummarisesByStatus` | звіт містить статус доданого платежу |
| `staleMonitorCountsOnlyProcessingPaymentsPastThreshold` | рахується лише старий `PROCESSING`, свіжий — ні |
| `auditRetentionDeletesOnlyOldEntries` | видаляється лише запис, старший за 30 днів |

`./mvnw verify` → `BUILD SUCCESS`, 96 модульних + 62 інтеграційних/e2e тести (з них 3 — `SchedulingJobsIT`).

## 5. Важливо для перевірки на 2 інстансах

Чистий `@Scheduled` **не координується між інстансами**: якщо підняти дві копії застосунку на спільну БД, кожне з
цих трьох завдань спрацює на **обох** інстансах одночасно. Для `AuditLogRetentionJob` це означає подвійний `DELETE`
(другий просто видалить 0 рядків), для звітів — дубльовані записи в логах. Саме цю проблему прибирає ShedLock —
див. `docs/SCHEDULING_HANDOFF.md`.
