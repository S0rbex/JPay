# JPay: фонові завдання — звіт

Завдання: 3 фонових завдання через `@Scheduled` і 3 через ShedLock, потім перевірка на 2 інстансах.
`@Scheduled`-частину (розділи 1–5) зробив Vitalii, ShedLock і перевірку на 2 інстансах (розділи 6–7) — Rodion.

## 1. Увімкнення

`@EnableScheduling` у `ukma.jpay.scheduling.SchedulingConfig`, `@EnableSchedulerLock` у
`ukma.jpay.scheduling.ShedLockConfig`. Усі завдання — окремий модуль Spring Modulith `scheduling`, який звертається до
БД лише через `JdbcClient`, тож не залежить від інших модулів (`ModularityTest` проходить).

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
# ShedLock-завдання (розділ 6)
jpay.scheduling.daily-summary.cron=0 0 * * * *
jpay.scheduling.retry-sweep.cron=0 */10 * * * *
jpay.scheduling.provider-health.cron=0 */15 * * * *
jpay.scheduling.provider-health.window=PT1H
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

Тести ShedLock-завдань — у розділі 6.5, загальний результат — у розділі 8.

## 5. Чому потрібен ShedLock

Чистий `@Scheduled` **не координується між інстансами**: якщо підняти дві копії застосунку на спільну БД, кожне з
цих трьох завдань спрацює на **обох** інстансах одночасно. Для `AuditLogRetentionJob` це означає подвійний `DELETE`
(другий просто видалить 0 рядків), для звітів — дубльовані записи в логах. Саме цю проблему прибирає ShedLock
(розділи 6–7).

## 6. ShedLock

ShedLock перед запуском завдання бере блокування в спільному сховищі — у нас це таблиця `shedlock` у тій самій
PostgreSQL. Блокування отримує лише один інстанс, решта цей запуск пропускає.

### 6.1. Залежності (`pom.xml`)

```xml
<shedlock.version>7.11.0</shedlock.version>

<dependency>
    <groupId>net.javacrumbs.shedlock</groupId>
    <artifactId>shedlock-spring</artifactId>
    <version>${shedlock.version}</version>
</dependency>
<dependency>
    <groupId>net.javacrumbs.shedlock</groupId>
    <artifactId>shedlock-provider-jdbc-template</artifactId>
    <version>${shedlock.version}</version>
</dependency>
```

Лінія 7.x — та, що зібрана під Spring Framework 7 / Spring Boot 4 (6.x — під Spring 6), тож узято 7.11.0.

### 6.2. Таблиці (`src/main/resources/data.sql`)

Hibernate ці таблиці не створює (у модуля `scheduling` немає сутностей JPA), тому вони в `data.sql` з
`CREATE TABLE IF NOT EXISTS`, і повторний старт або другий інстанс їх не ламають.

```sql
CREATE TABLE IF NOT EXISTS shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
```

Поряд — три таблиці, у які пишуть самі ShedLock-завдання: `payment_daily_summary`, `payment_retry_queue`,
`provider_health_snapshot`. У кожному рядку є `computed_by` / `queued_by` — ім'я хоста інстансу, тож у БД видно, хто
виконав запуск. Таблиці інших модулів (`payments`, `payment_attempts`, `payment_providers`) завдання лише читають.

### 6.3. Конфіг (`ShedLockConfig`)

```java
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT5M")
class ShedLockConfig {

    @Bean
    LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(
                JdbcTemplateLockProvider.Configuration.builder()
                        .withJdbcTemplate(new JdbcTemplate(dataSource))
                        .usingDbTime()   // час бере БД, а не інстанс
                        .build());
    }
}
```

`usingDbTime()` — `lock_until` і `locked_at` рахуються за годинником PostgreSQL, тож розбіжність годинників між
інстансами не впливає на блокування.

### 6.4. Завдання

Кожне — `@Scheduled` + `@SchedulerLock` з унікальною назвою. На початку методу `LockAssert.assertLocked()`: якщо
блокування не налаштоване, завдання впаде, а не виконається тихо на всіх інстансах.

| Клас | Тригер | `@SchedulerLock name` | Що робить | Що буде без блокування |
|---|---|---|---|---|
| `DailyPaymentSummaryJob` | `cron` `0 0 * * * *` (щогодини) | `dailyPaymentSummary` | рахує платежі за поточну добу (усього / `SUCCEEDED` / `FAILED`) і додає рядок у `payment_daily_summary` | дубль рядка за кожну годину |
| `FailedPaymentRetrySweepJob` | `cron` `0 */10 * * * *` (кожні 10 хв) | `failedPaymentRetrySweep` | ставить у `payment_retry_queue` усі `FAILED`-платежі, яких там ще немає | два інстанси одночасно ставлять ті самі платежі, другий падає на первинному ключі |
| `ProviderHealthSnapshotJob` | `cron` `0 */15 * * * *` (кожні 15 хв) | `providerHealthSnapshot` | для кожного провайдера рахує спроби оплати за останню годину і скільки з них `FAILED`, пише рядок у `provider_health_snapshot` | подвоєні знімки, зламана статистика |

Параметри блокування в усіх трьох: `lockAtLeastFor = "PT30S"`, `lockAtMostFor = "PT4M"` (summary) / `"PT5M"`
(sweep, health). Приклад:

```java
@Scheduled(cron = "${jpay.scheduling.daily-summary.cron:0 0 * * * *}")
@SchedulerLock(name = "dailyPaymentSummary", lockAtLeastFor = "PT30S", lockAtMostFor = "PT4M")
public void run() {
    LockAssert.assertLocked();
    Summary summary = recordSummary(LocalDate.now(ZoneOffset.UTC));
    log.info("Daily payment summary for {}: ...", ...);
}
```

- `lockAtMostFor` — найдовше, скільки тримається блокування, якщо інстанс упав посеред виконання (потім його зможе
  взяти інший).
- `lockAtLeastFor` — найменше, скільки блокування тримається навіть після швидкого завершення, щоб інстанс з трохи
  відсталим годинником не запустив те саме завдання вдруге одразу після першого.

### 6.5. Тести (`ShedLockJobsIT`)

`src/test/java/ukma/jpay/scheduling/ShedLockJobsIT.java`, PostgreSQL через Testcontainers, як `SchedulingJobsIT`.
Cron-тригери трьох завдань у тесті вимкнені (`-`), щоб справжній планувальник не взяв блокування посеред тесту.
Блокування «іншого інстансу» тест бере вручну через `LockProvider.lock(...)`.

| Тест | Перевіряє |
|---|---|
| `dailySummaryCountsOnlyThatDaysPaymentsByOutcome` | у підсумок потрапляють лише платежі цієї доби, рядок з `computed_by` = хост |
| `dailySummaryIsSkippedWhileAnotherInstanceHoldsTheLock` | поки блокування тримає «інший інстанс», запуск пропускається; після звільнення — виконується |
| `lockAtLeastForBlocksAnImmediateSecondRun` | другий запуск одразу після першого пропускається, у `shedlock` блокування на 30 с з `locked_by` = хост |
| `retrySweepQueuesEachFailedPaymentOnce` | у чергу йде лише `FAILED`, повторний прохід нічого не додає |
| `retrySweepIsSkippedWhileAnotherInstanceHoldsTheLock` | під чужим блокуванням платіж у чергу не потрапляє |
| `providerHealthSnapshotCountsAttemptsWithinWindow` | рахуються спроби лише за останню годину, `FAILED` окремо |
| `providerHealthSnapshotIsSkippedWhileAnotherInstanceHoldsTheLock` | під чужим блокуванням знімок не пишеться |

## 7. Перевірка на 2 інстансах

Мета: показати, що чистий `@Scheduled` виконується на кожному інстансі, а ShedLock-завдання — лише на одному.

### 7.1. Запуск

Дві копії застосунку на одну PostgreSQL через Docker Compose. Файл `compose.two-instances.yaml` доповнює основний
`compose.yaml`:

- замість фіксованого `8080:8080` — діапазон `8080-8081:8080`, щоб другий контейнер мав свій порт;
- кожен інстанс пише файл логу у свій `/tmp/logs`, а не у спільний том `app-logs`;
- короткі розклади, щоб кожне завдання спрацьовувало раз на хвилину у свою секунду:

| Завдання | Блокування | Секунда |
|---|---|---|
| `StalePaymentMonitorJob` | ні | :05 |
| `AuditLogRetentionJob` | ні | :15 |
| `DailyPaymentSummaryJob` | ShedLock | :30 |
| `PaymentReportJob` | ні | кожну хвилину від старту інстансу |
| `FailedPaymentRetrySweepJob` | ShedLock | :40 |
| `ProviderHealthSnapshotJob` | ShedLock | :50 |

- `LOGGING_LEVEL_NET_JAVACRUMBS_SHEDLOCK=DEBUG` — ShedLock пише `Locked '<name>'`, коли інстанс узяв блокування, і
  `Not executing '<name>'. It's locked.`, коли пропустив запуск.

```bash
C="docker compose -p jpay-shedlock -f compose.yaml -f compose.two-instances.yaml"
$C up -d --build --scale app=1                 # БД + перший інстанс; Hibernate створює схему
$C up -d --no-recreate --scale app=2           # другий інстанс на ту саму БД
$C logs -f app
$C exec db psql -U jpay -d jpay -c 'SELECT * FROM shedlock'
$C down -v
```

Другий інстанс піднято вже після першого: якщо обидва стартують на порожній БД одночасно, обидва Hibernate
(`ddl-auto=update`) намагаються створити ті самі таблиці. Перед запуском у БД додано 3 платежі (`SUCCEEDED`,
`FAILED`, `PROCESSING`) і 3 спроби, щоб завданням було що рахувати.

Інстанси: `jpay-shedlock-app-1` (hostname `699e8e606927`, порт 8080) і `jpay-shedlock-app-2` (hostname
`15b0fce491d7`, порт 8081). ShedLock записує hostname у `locked_by`, завдання — у `computed_by` / `queued_by`.

### 7.2. Логи обох інстансів

Рядки завдань за 3 хвилини, коли працювали обидва інстанси (вирівняно за часом):

![Логи двох інстансів поряд](screenshots/20-two-instances-logs.png)

- **`@Scheduled` без ShedLock** (синій): `StalePaymentMonitorJob` (:05), `AuditLogRetentionJob` (:15) і
  `PaymentReportJob` щохвилини з'являються в **обох** колонках — кожне завдання виконалося двічі.
- **ShedLock** (зелений / червоний): на кожну секунду :30, :40, :50 завдання виконується лише в **одній** колонці, у
  другій — `Not executing '...'. It's locked.` Блокування бере той інстанс, що встиг першим, тому виконавець
  змінюється: `dailyPaymentSummary` о 21:14:30 узяв app-2, о 21:15:30 і 21:16:30 — app-1.

За весь запуск (21:13:30–21:18:43 UTC):

| Завдання | Тиків | Виконав app-1 | Виконав app-2 | Пропущено через блокування |
|---|---|---|---|---|
| `StalePaymentMonitorJob` | 5 | 5 | 5 | — |
| `AuditLogRetentionJob` | 5 | 5 | 5 | — |
| `PaymentReportJob` | `fixedRate` | 6 | 5 | — |
| `DailyPaymentSummaryJob` | 6 | 3 | 3 | 5 (app-1: 3, app-2: 2) |
| `FailedPaymentRetrySweepJob` | 6 | 4 | 2 | 6 (app-1: 2, app-2: 4) |
| `ProviderHealthSnapshotJob` | 5 | 5 | 0 | 5 (app-2) |

Без блокування кожне завдання виконано на обох інстансах (2 × тики), з ShedLock — рівно раз на тик (app-1 + app-2
= тики). Перший тик `dailyPaymentSummary` (21:13:30) був ще до старту app-2 (21:13:36), тому пропусків 5, а не 6.
`PaymentReportJob` іде з `fixedRate` від старту кожного інстансу, app-1 стартував раніше — на одне спрацювання більше.

### 7.3. Таблиця `shedlock` і результати завдань

Після зупинки обох інстансів:

![shedlock і таблиці завдань](screenshots/21-shedlock-table.png)

- `shedlock` — по одному рядку на назву блокування. `locked_by` — hostname інстансу, який виконав **останній** запуск
  (`dailyPaymentSummary` — app-2, інші два — app-1). `lock_until - locked_at` = 30 с: завдання відпрацювало за
  мілісекунди, але `lockAtLeastFor = PT30S` тримає блокування.
- `payment_daily_summary` — рівно **один** рядок на кожен тик (21:13:30 … 21:18:30), то від одного, то від іншого
  інстансу. Без ShedLock тут було б по два рядки на тик.
- `provider_health_snapshot` — один знімок (2 провайдери) на тик.
- `payment_retry_queue` — `FAILED`-платіж стоїть у черзі один раз; наступні проходи обох інстансів його не дублювали.

## 8. Результати тестів

```
./mvnw clean verify
[INFO] Tests run: 96, Failures: 0, Errors: 0, Skipped: 0     ← модульні (surefire)
[INFO] Tests run: 69, Failures: 0, Errors: 0, Skipped: 0     ← інтеграційні + e2e (failsafe), з них ShedLockJobsIT = 7, SchedulingJobsIT = 3
[INFO] BUILD SUCCESS
```

![./mvnw clean verify](screenshots/22-shedlock-tests.png)

Лише фонові завдання:
`./mvnw verify -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='ShedLockJobsIT,SchedulingJobsIT'`.

## 9. Архів

```bash
git archive --format=zip --output=JPay.zip HEAD
```
