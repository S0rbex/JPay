# Фонові завдання: що лишилось зробити (ShedLock + перевірка + вивантаження)

`@Scheduled`-частину зроблено (`docs/SCHEDULING_REPORT.md`, модуль `ukma.jpay.scheduling`). Тобі лишаються:

| № | Пункт | Хто |
|---|---|---|
| 1 | 3 фонових завдання через ShedLock | ⬜ ти |
| 2 | Перевірити логіку на 2 запущених інстансах | ⬜ ти + Vitalii |
| 3 | Звіт + архів на DistEdu | ⬜ ти + Vitalii |

## 1. ShedLock: 3 завдання

ShedLock бере розподілене блокування у спільному сховищі (наша БД — PostgreSQL), тож на кількох інстансах завдання
виконує лише **один**. Це демонструє різницю з чистим `@Scheduled`.

### 1.1. Залежності (`pom.xml`)

```xml
<dependency>
    <groupId>net.javacrumbs.shedlock</groupId>
    <artifactId>shedlock-spring</artifactId>
    <version>6.3.0</version> <!-- постав актуальну 6.x, сумісну зі Spring 7 -->
</dependency>
<dependency>
    <groupId>net.javacrumbs.shedlock</groupId>
    <artifactId>shedlock-provider-jdbc-template</artifactId>
    <version>6.3.0</version>
</dependency>
```

### 1.2. Таблиця блокувань

Hibernate її не створює — додай у `src/main/resources/data.sql` (виконується при старті, `spring.sql.init.mode`):

```sql
CREATE TABLE IF NOT EXISTS shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMP(3) NOT NULL,
    locked_at  TIMESTAMP(3) NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
```

(H2 у тестах теж це проковтне. Якщо ні — поклади DDL у профіль/скрипт для Postgres.)

### 1.3. Конфіг

Додай у модуль `scheduling` (поряд із `SchedulingConfig`):

```java
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT5M")
class ShedLockConfig {

    @Bean
    LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(
                JdbcTemplateLockProvider.Configuration.builder()
                        .withJdbcTemplate(new JdbcTemplate(dataSource))
                        .usingDbTime()            // час бере БД, не інстанс — важливо для кількох вузлів
                        .build());
    }
}
```

### 1.4. Самі завдання

3 нових `@Scheduled`-методи, кожен додатково з `@SchedulerLock(name = "...")`. Назва має бути **унікальна** на
кожне завдання. Ідеї (щоб не дублювати мої read-only звіти — зроби такі, де подвійний запуск реально помітний):

| Завдання | Тригер | Суть | `@SchedulerLock name` |
|---|---|---|---|
| `DailyPaymentSummaryJob` | cron, напр. щогодини | рахує платежі за добу і пише один підсумковий рядок у якусь таблицю (напр. `payment_daily_summary`) | `dailyPaymentSummary` |
| `FailedPaymentRetrySweepJob` | cron кожні 10 хв | знаходить `FAILED` платежі й позначає до повтору / логує | `failedPaymentRetrySweep` |
| `ExpiredLockCleanupJob` або власне | cron | будь-яка періодична зміна в БД, яку видно, якщо виконати двічі | унікальна назва |

Приклад методу:

```java
@Scheduled(cron = "${jpay.scheduling.daily-summary.cron:0 0 * * * *}")
@SchedulerLock(name = "dailyPaymentSummary", lockAtLeastFor = "PT30S", lockAtMostFor = "PT4M")
public void run() { ... }
```

- `lockAtMostFor` — максимум, на який тримається лок (на випадок падіння інстансу).
- `lockAtLeastFor` — мінімум, щоб два інстанси з трохи різним годинником не виконали завдання двічі поспіль.
- Тримай усі ShedLock-завдання в тому ж модулі `scheduling`, працюй через `JdbcClient`/`JdbcTemplate`, щоб не
  зламати `ModularityTest`.

### 1.5. Тести

За зразком `SchedulingJobsIT` (той самий пакет, Testcontainers) перевір логіку кожного ShedLock-завдання. Для самого
факту блокування можна в тесті взяти лок вручну через `LockProvider.lock(...)` і переконатися, що повторний виклик
завдання пропускається.

## 2. Перевірка на 2 інстансах

Мета: показати різницю.

1. Підніми PostgreSQL і дві копії застосунку на спільну БД. Найпростіше — `docker compose up -d --build --scale app=2`
   (прибери з `app` фіксований `ports`, або постав діапазон, бо два контейнери не сядуть на один порт). Або запусти
   два jar-и на різних портах з однаковими `SPRING_DATASOURCE_*`.
2. Дай завданням спрацювати (підкрути cron на короткий інтервал на час тесту).
3. Дивись логи обох інстансів:
   - **`@Scheduled` без ShedLock** (мої 3 завдання) → відповідний рядок логу з'являється на **обох** інстансах.
   - **ShedLock-завдання** → виконується лише на **одному**; у таблиці `shedlock` видно рядок з `locked_by` того
     інстансу. `SELECT * FROM shedlock;`
4. Збережи скриншоти: логи обох інстансів поряд і вміст таблиці `shedlock`.

## 3. Звіт і архів

1. Додай у `docs/SCHEDULING_REPORT.md` розділ «ShedLock» (залежності, таблиця, конфіг, 3 завдання) і розділ
   «Перевірка на 2 інстансах» зі скриншотами (`docs/screenshots/`, нумерація з наступного вільного номера).
2. Закоміть усе.
3. Архів: `git archive --format=zip --output=JPay.zip HEAD`.
4. Завантаж `JPay.zip` і звіт на DistEdu.

## Чекліст

- [ ] 3 ShedLock-завдання з унікальними `@SchedulerLock name`, таблиця `shedlock`, `LockProvider`
- [ ] Тести ShedLock-завдань, `./mvnw verify` — `BUILD SUCCESS`
- [ ] 2 інстанси: `@Scheduled` спрацьовує на обох, ShedLock — на одному (скриншоти + `shedlock`)
- [ ] Звіт доповнено, архів зібрано і вивантажено на DistEdu
