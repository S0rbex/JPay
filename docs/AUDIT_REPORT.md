# JPay: аспектний аудит бізнес-операцій — звіт

Підсистема аудиту записує кожен виклик бізнес-методу в таблицю `audit_log`: хто, який метод, з якими аргументами,
що повернув або який виняток кинув і коли. Завдання з 6 пунктів; пункти 1–3 зробив Rodion Shapoval, пункти 4–6 —
Vitalii Martynyshyn. Нижче повний опис.

## 1. Файли

| Файл | Що робить |
|---|---|
| `src/main/java/ukma/jpay/audit/AuditAction.java` | Анотація `@AuditAction`. `value` — назва операції (`"PAYMENT_CREATE"`); без неї береться `Клас.метод` |
| `src/main/java/ukma/jpay/audit/AuditAspect.java` | Аспект з порадою `@Around`: користувач, метод, аргументи, результат, виняток, час |
| `src/main/java/ukma/jpay/audit/AuditLogWriter.java` | Запис одного рядка в **окремій транзакції** (`REQUIRES_NEW`) — пункт 4 |
| `src/main/java/ukma/jpay/audit/AuditLogEntity.java` | JPA-сутність, таблиця `audit_log` |
| `src/main/java/ukma/jpay/audit/AuditLogRepository.java` | `JpaRepository<AuditLogEntity, Long>` |
| `src/test/java/ukma/jpay/integration/AuditLogIT.java` | Інтеграційні тести підсистеми (пункт 5) |
| 4 сервіси в `payments/service/*ServiceImpl.java` | 13 методів позначені `@AuditAction` |

`audit` — окремий модуль Spring Modulith, не залежить від `payments` (це `payments` використовує його анотацію);
`ModularityTest` це перевіряє.

## 2. Як працює аспект (пункти 1–3)

```java
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)      // аспект ЗОВНІ транзакції сервісу
class AuditAspect {

    @Around("@annotation(ukma.jpay.audit.AuditAction)")
    public Object audit(ProceedingJoinPoint joinPoint) throws Throwable {
        Instant occurredAt = Instant.now();
        long startedNanos = System.nanoTime();
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        AuditAction auditAction = signature.getMethod().getAnnotation(AuditAction.class);
        String action   = auditAction.value().isBlank() ? methodName : auditAction.value();
        String username = currentUsername();                       // з SecurityContextHolder або "anonymous"
        String arguments = describeArguments(...);                 // JSON {ім'я параметра: значення}

        try {
            Object result = joinPoint.proceed();
            save(AuditLogEntity.success(occurredAt, elapsedMillis(startedNanos), username, action,
                    methodName, arguments, toJson(result)), action);
            return result;
        } catch (Throwable exception) {
            try {
                writer.write(AuditLogEntity.failure(occurredAt, elapsedMillis(startedNanos), username, action,
                        methodName, arguments, exception));
            } catch (RuntimeException auditFailure) {
                exception.addSuppressed(auditFailure);             // не маскуємо оригінальний виняток
                log.warn("Could not write audit record for failed action {}", action, auditFailure);
            }
            throw exception;                                       // кидаємо ТОЙ САМИЙ об'єкт далі
        }
    }
}
```

Поточний користувач береться з `SecurityContextHolder`; якщо входу немає або це анонім — записується `anonymous`.
Аргументи та результат серіалізуються в JSON (Jackson 3, `tools.jackson`); довгі значення обрізаються до 4000
символів, повідомлення винятку — до 1000. Час початку (`occurred_at`) фіксується до `proceed()`, тривалість
(`duration_ms`) — через `System.nanoTime()`.

### Які методи аудитуються

| Сервіс | Методи → `action` |
|---|---|
| `MerchantServiceImpl` | `create` → `MERCHANT_CREATE`, `update` → `MERCHANT_UPDATE`, `delete` → `MERCHANT_DELETE` |
| `ProviderServiceImpl` | `create` → `PROVIDER_CREATE`, `update` → `PROVIDER_UPDATE`, `delete` → `PROVIDER_DELETE` |
| `PaymentServiceImpl` | `create` → `PAYMENT_CREATE`, `updateReference` → `PAYMENT_UPDATE_REFERENCE`, `delete` → `PAYMENT_DELETE`, `updateStatus` → `PAYMENT_UPDATE_STATUS` |
| `PaymentAttemptServiceImpl` | `create` → `ATTEMPT_CREATE`, `updateResult` → `ATTEMPT_UPDATE_RESULT`, `delete` → `ATTEMPT_DELETE` |

Читання (`get`, `list`) не аудитуються навмисно.

## 3. Пункт 4: збереження аудиту при помилках без маскування винятку

**Проблема.** Сервісні методи транзакційні (`@Transactional`). Якщо писати рядок аудиту всередині цієї транзакції,
то при помилці бізнес-операції `rollback` відкотив би і запис аудиту — факт помилки було б втрачено. Додатково, якщо
сам запис аудиту впаде (flush валідації), його виняток міг би підмінити оригінальний.

**Рішення (3 кроки, усі обов'язкові разом):**

1. **Окрема транзакція для запису.** `AuditLogWriter.write(...)` позначено
   `@Transactional(propagation = Propagation.REQUIRES_NEW)`. Запис аудиту призупиняє транзакцію сервісу і комітиться
   сам по собі, тому переживає `rollback` бізнес-операції. Це окремий бін: виклик `this.write(...)` з аспекту пройшов
   би повз проксі і `REQUIRES_NEW` не спрацював би.
2. **Аспект зовні транзакції** — `@Order(Ordered.HIGHEST_PRECEDENCE)`. Тоді транзакція сервісу відкривається і
   комітиться всередині `joinPoint.proceed()`, і помилки на коміті (наприклад відкладена валідація сутності) аспект
   бачить як кинутий виняток.
3. **Не маскувати оригінальний виняток.** Якщо запис аудиту сам впав, його додаємо через `addSuppressed(...)` і
   логуємо, а далі кидаємо **той самий** об'єкт винятку бізнес-операції без обгортання.

Два види помилок валідації:
- **Погане тіло HTTP-запиту** відхиляє `@Valid` у контролері **до** виклику сервісу → сервіс не викликається, рядка
  аудиту немає, і це правильно.
- **Валідація на рівні сутності/бізнес-правило** (приклади нижче) → сервіс викликано, рядок аудиту зберігається з
  `exception_thrown = true`, а виняток доходить до клієнта незмінним.

## 4. Таблиця `audit_log`

Створюється Hibernate автоматично (`ddl-auto`). DDL під PostgreSQL:

```sql
CREATE TABLE audit_log (
    id                BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    occurred_at       TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    duration_ms       BIGINT NOT NULL,
    username          VARCHAR(100) NOT NULL,
    action            VARCHAR(100) NOT NULL,
    method_name       VARCHAR(255) NOT NULL,
    arguments         VARCHAR(4000),
    result            VARCHAR(4000),
    exception_thrown  BOOLEAN NOT NULL,
    exception_type    VARCHAR(255),
    exception_message VARCHAR(1000)
);
CREATE INDEX idx_audit_log_occurred_at ON audit_log (occurred_at);
CREATE INDEX idx_audit_log_action      ON audit_log (action);
```

## 5. Запити для перегляду журналу

```sql
-- загальний огляд
SELECT id, occurred_at, username, action, method_name, exception_thrown
FROM audit_log ORDER BY id;

-- лише помилки
SELECT id, occurred_at, username, action, exception_type, exception_message
FROM audit_log WHERE exception_thrown ORDER BY id;

-- зведення по користувачу й операції
SELECT username, action, count(*) AS calls, round(avg(duration_ms), 1) AS avg_ms
FROM audit_log GROUP BY username, action ORDER BY username, action;
```

## 6. Приклади записів у таблиці

Отримані реальним прогоном сценаріїв проти PostgreSQL (аспект + `REQUIRES_NEW`). Перший запит:

```
id  occurred_at                  user    action           method_name                  exc    exception_type
1   2026-11-29 01:25:44.766689   admin   PROVIDER_CREATE  ProviderServiceImpl.create   false  -
2   2026-11-29 01:25:44.832739   admin   PROVIDER_CREATE  ProviderServiceImpl.create   true   ukma.jpay.payments.error.DuplicateProviderException
3   2026-11-29 01:25:44.839718   admin   PROVIDER_CREATE  ProviderServiceImpl.create   true   org.springframework.transaction.TransactionSystemException
4   2026-11-29 01:25:44.855902   admin   MERCHANT_CREATE  MerchantServiceImpl.create   false  -
5   2026-11-29 01:25:44.907834   admin   PAYMENT_CREATE   PaymentServiceImpl.create    true   ukma.jpay.payments.error.UnsupportedCurrencyException
```

Деталі (`arguments` / `result` / `exception_message`):

| # | Сценарій | arguments | result | exception_message |
|---|---|---|---|---|
| 1 | **успіх** | `{"id":"demo-pay","name":"Demo Pay","priority":3}` | `{"id":"demo-pay","name":"Demo Pay","priority":3}` | — |
| 2 | **бізнес-правило** (дубль `stripe`) | `{"id":"stripe","name":"Again","priority":1}` | `null` | `Provider already exists: stripe` |
| 3 | **валідація** (`name=""`, `priority=0`) | `{"id":"bad-1","name":"","priority":0}` | `null` | `Could not commit JPA transaction` |
| 4 | успіх | `{"name":"Demo Shop",...,"providerIds":["stripe"]}` | `{"id":"85e2…","name":"Demo Shop",...}` | — |
| 5 | **rollback бізнес-даних** (валюта JPY без провайдера) | `{"merchantId":"85e2…","amount":12.50,"currency":"JPY",...}` | `null` | `No provider supports currency: JPY` |

Важливі деталі:

- **Рядок 5** доводить пункт 4: платіж у БД **не створено** (транзакція сервісу відкотилась), але рядок аудиту
  зберігся, бо писався в окремій транзакції.
- **Рядок 3** (валідація): записаний тип — `TransactionSystemException`. Це не маскування: сутність
  `PaymentProviderEntity` має `@NotBlank name` і `@Min(1) priority`, валідація спрацьовує на коміті JPA-транзакції;
  Spring віддає `TransactionSystemException`, у `cause` якого лежить `jakarta.validation.ConstraintViolationException`.
  Клієнт отримує саме цю помилку, аспект її не підмінює.
- **Виняток не поглинається**: у кожному з рядків 2, 3, 5 оригінальний виняток після запису аудиту кидається далі.
  HTTP-поведінка не змінилась — дубль провайдера через `POST /api/v1/providers` як і раніше дає `409`
  (`type = urn:jpay:problem:duplicate-provider`), що перевіряє тест `duplicateProviderOverHttpStillReturns409AndIsAudited`.

## 7. Інтеграційні тести (пункт 5)

`src/test/java/ukma/jpay/integration/AuditLogIT.java` (PostgreSQL через Testcontainers). Викликає **сервіси** і
перевіряє рядки в `audit_log` через `JdbcClient`. Клас **не** `@Transactional` — щоб бачити реальний rollback.

| Тест | Перевіряє |
|---|---|
| `successfulOperationIsAudited` | успіх → рядок з `username`, `method_name`, `arguments`, `result`, `exception_thrown=false`, `occurred_at` |
| `businessRuleViolationIsAuditedAndExceptionIsNotMasked` | дубль → кинуто саме `DuplicateProviderException`, у таблиці рядок з `exception_thrown=true` |
| `failingTransactionalOperationRollsBackBusinessDataButKeepsAuditRow` | валюта JPY → платежу в БД немає, рядок аудиту є |
| `validationErrorIsAuditedAndExceptionIsNotMasked` | `name=""`, `priority=0` → виняток кинуто, рядок аудиту з `exception_thrown=true` |
| `callWithoutAuthenticatedUserIsAuditedAsAnonymous` | без входу → `username='anonymous'` |
| `duplicateProviderOverHttpStillReturns409AndIsAudited` | через HTTP статус `409` не змінився, рядок аудиту є |

## 8. Результати тестів

`./mvnw verify`:

```
[INFO] Results:
[INFO] Tests run: 96, Failures: 0, Errors: 0, Skipped: 0     ← модульні (surefire)
...
[INFO] Tests run: 59, Failures: 0, Errors: 0, Skipped: 0     ← інтеграційні + e2e (failsafe), з них AuditLogIT = 6
[INFO] BUILD SUCCESS
```

Лише аудит:
`./mvnw verify -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=AuditLogIT` → `Tests run: 6, Failures: 0`.

> Скриншоти консолі (`./mvnw verify` і psql-запити з розділів 5–6) покласти в `docs/screenshots/`, нумерація з `20-`.

## 9. Архів

```bash
git archive --format=zip --output=JPay.zip HEAD   # лише закомічені файли, без target/, .env, .idea, logs/
```
