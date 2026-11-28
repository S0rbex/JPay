# Аудит бізнес-операцій: що зроблено і що залишилось

Завдання складається з 6 пунктів. **Пункти 1–3 уже зроблені** і лежать у `main`. Тобі лишаються **пункти 4–6**:

| № | Пункт | Стан |
|---|---|---|
| 1 | Анотація `@AuditAction` | ✅ готово |
| 2 | Аспект `@Around`: користувач, метод, аргументи, результат, виняток, час | ✅ готово |
| 3 | `AuditLogEntity` + репозиторій Spring Data JPA, окрема таблиця `audit_log` | ✅ готово |
| 4 | Записи аудиту зберігаються при помилках валідації/бізнес-правил, виняток не маскується і не поглинається | ⬜ **тобі** |
| 5 | Інтеграційні тести, які викликають сервіси і перевіряють рядки в `audit_log` | ⬜ **тобі** |
| 6 | Архів проєкту + звіт (запити, приклади рядків таблиці, результати тестів) | ⬜ **тобі** |

## 0. Як запустити

- JDK 25 і запущений Docker (інтеграційні тести піднімають PostgreSQL через Testcontainers).
- `./mvnw test` — юніт-тести на H2, без Docker (~1 хв).
- `./mvnw verify` — усе разом з інтеграційними тестами (`*IT.java`) і Playwright (~5 хв).
- Лише твій тест: `./mvnw verify -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=AuditLogIT`.

## 1. Що вже зроблено (пункти 1–3)

### Файли

| Файл | Що робить |
|---|---|
| `src/main/java/ukma/jpay/audit/AuditAction.java` | Анотація для методів. `value` — назва операції (`"PAYMENT_CREATE"`). Без `value` береться `Клас.метод` |
| `src/main/java/ukma/jpay/audit/AuditAspect.java` | Аспект з порадою `@Around("@annotation(auditAction)")` |
| `src/main/java/ukma/jpay/audit/AuditLogEntity.java` | JPA-сутність, таблиця `audit_log` |
| `src/main/java/ukma/jpay/audit/AuditLogRepository.java` | `JpaRepository<AuditLogEntity, Long>` + запити `findByActionOrderByIdAsc`, `findByUsernameOrderByIdAsc`, `findByExceptionThrownTrueOrderByIdAsc` |
| `pom.xml` | додано `spring-boot-starter-aspectj` |
| 4 сервіси в `payments/service/*ServiceImpl.java` | 13 методів позначені `@AuditAction` |

`audit` — окремий модуль Spring Modulith. Він не залежить від `payments`, це `payments` використовує його анотацію.
`ModularityTest` це перевіряє. Не імпортуй класи з `payments` в `audit`.

### Як працює аспект

1. До виклику методу: запам'ятовує час початку (`Instant.now()`), бере користувача з `SecurityContextHolder`
   (немає входу або анонім → `anonymous`), назву методу, аргументи (JSON з іменами параметрів).
2. Викликає метод (`joinPoint.proceed()`).
3. Успіх → зберігає рядок з результатом (JSON) і `exception_thrown = false`, повертає результат.
4. Виняток → зберігає рядок з `exception_thrown = true`, класом і повідомленням винятку, **кидає той самий виняток далі**.

Довгі значення обрізаються до 4000 символів (`arguments`, `result`) і 1000 (`exception_message`).
JSON серіалізується через `JsonMapper` (Jackson 3, пакет `tools.jackson`, не `com.fasterxml`).

### Таблиця `audit_log`

Створюється Hibernate автоматично (`ddl-auto`).

| Колонка | Тип | Зміст |
|---|---|---|
| `id` | bigint, identity | |
| `occurred_at` | timestamp(6) with time zone | точний час початку операції |
| `duration_ms` | bigint | скільки тривала |
| `username` | varchar(100) | хто викликав (`admin`, `user`, `anonymous`) |
| `action` | varchar(100) | `PAYMENT_CREATE` тощо |
| `method_name` | varchar(255) | `PaymentServiceImpl.create` |
| `arguments` | varchar(4000) | `{"merchantId":"…","amount":12.50,…}` |
| `result` | varchar(4000) | JSON результату, `null` для `void` і при винятку |
| `exception_thrown` | boolean | чи був виняток |
| `exception_type` | varchar(255) | повне ім'я класу винятку |
| `exception_message` | varchar(1000) | повідомлення винятку |

### Які методи аудитуються

| Сервіс | Методи → `action` |
|---|---|
| `MerchantServiceImpl` | `create` → `MERCHANT_CREATE`, `update` → `MERCHANT_UPDATE`, `delete` → `MERCHANT_DELETE` |
| `ProviderServiceImpl` | `create` → `PROVIDER_CREATE`, `update` → `PROVIDER_UPDATE`, `delete` → `PROVIDER_DELETE` |
| `PaymentServiceImpl` | `create` → `PAYMENT_CREATE`, `updateReference` → `PAYMENT_UPDATE_REFERENCE`, `delete` → `PAYMENT_DELETE`, `updateStatus` → `PAYMENT_UPDATE_STATUS` |
| `PaymentAttemptServiceImpl` | `create` → `ATTEMPT_CREATE`, `updateResult` → `ATTEMPT_UPDATE_RESULT`, `delete` → `ATTEMPT_DELETE` |

Читання (`get`, `list`) не аудитуються навмисно. `updateStatus` викликає вебхук без входу, тому там `anonymous`.

### Приклади рядків (перевірено на H2)

```
1 | 2026-11-28T22:04:11.673899Z | 25ms | admin     | PROVIDER_CREATE | ProviderServiceImpl.create | args={"id":"audit-test","name":"Audit Test","priority":7} | result={"id":"audit-test","name":"Audit Test","priority":7} | exc=false
3 | 2026-11-28T22:04:11.726592Z | 24ms | admin     | MERCHANT_CREATE | MerchantServiceImpl.create | args={"name":"Audit Shop","contactEmail":"Audit@Shop.test","defaultCurrency":"USD","providerIds":["stripe"]} | result={"id":"b375…","name":"Audit Shop","contactEmail":"audit@shop.test",…} | exc=false
4 | 2026-11-28T22:04:11.769306Z | 15ms | admin     | PAYMENT_CREATE  | PaymentServiceImpl.create  | args={"merchantId":"b375…","amount":12.50,"currency":"USD","merchantReference":"order-audit"} | result={"id":"2eec…","status":"PROCESSING",…} | exc=false
6 | 2026-11-28T22:04:11.799598Z |  1ms | anonymous | PROVIDER_UPDATE | ProviderServiceImpl.update | args={"providerId":"audit-test","name":"Renamed","priority":8} | result={…} | exc=false
```

**Зверни увагу: рядків 2 і 5 немає.** Це були виклики з помилкою (`DuplicateProviderException` і
`UnsupportedCurrencyException`). Аспект їх записав, але запис відкотився разом із бізнес-транзакцією. Це і є пункт 4.

## 2. Що зробити тобі

### Пункт 4. Записи аудиту при помилках

**Проблема.** Сервісні методи мають `@Transactional`. Аспект аудиту зараз працює *всередині* цієї транзакції, тому
`repository.save(...)` у `catch` приєднується до неї. Виняток → rollback → запис аудиту зникає. Місце позначене
коментарем `Part 2 of the assignment` в `AuditAspect.audit`.

Друга проблема — маскування, і вона вже відтворюється. Виклик `providerService.create("bad", "", 0)` напряму, повз
контролер, кидає `jakarta.validation.ConstraintViolationException`: у `PaymentProviderEntity` стоять `@NotBlank name`
і `@Min(1) priority`. Але кидає її не сервіс, а рядок `repository.save(AuditLogEntity.failure(...))` в аспекті
(`AuditAspect.java:55`). Як так виходить:

1. Провайдер має власний `id`, тож Hibernate відкладає `INSERT` до flush. Метод сервісу завершується без помилки.
2. Аспект зберігає рядок аудиту. Його ключ `IDENTITY`, тому Hibernate вставляє його одразу, а перед цим виконує
   відкладені вставки, тобто й провайдера. Валідація падає вже всередині коду аспекту.
3. `catch` аспекту знову викликає `save`, той знову робить flush і кидає новий виняток. Оригінальний виняток
   губиться.

**Що зробити:**

1. **Окрема транзакція для запису.** Створи в пакеті `ukma.jpay.audit` бін, наприклад `AuditLogWriter`, з методом
   `@Transactional(propagation = Propagation.REQUIRES_NEW) void write(AuditLogEntity entry)`. Аспект має викликати
   його, а не репозиторій напряму. Саме окремий бін: виклик `this.write(...)` усередині аспекту пройде повз проксі,
   і `REQUIRES_NEW` не спрацює.
2. **Не маскувати оригінальний виняток.** Якщо збереження аудиту саме впало (БД недоступна тощо), це не повинно
   підмінити виняток бізнес-операції:
   ```java
   } catch (Throwable exception) {
       try {
           writer.write(AuditLogEntity.failure(...));
       } catch (RuntimeException auditFailure) {
           exception.addSuppressed(auditFailure);
           log.warn("Could not write audit record for {}", action, auditFailure);
       }
       throw exception; // завжди той самий об'єкт, без обгортання в інший виняток
   }
   ```
   Вирішіть, що робити, якщо аудит не записався при *успішній* операції. Найпростіше: так само залогувати і
   повернути результат.
3. **Аспект має бути зовні транзакції.** Постав `@Order(Ordered.HIGHEST_PRECEDENCE)` на `AuditAspect`. Цей крок
   обов'язковий разом із кроком 1. Після `REQUIRES_NEW` запис аудиту йде в окремий persistence context і більше не
   змушує бізнес-сутності вставлятися раніше. Їхній flush переїде на коміт транзакції сервісу. Якщо аспект при
   цьому лишиться всередині транзакції, він встигне записати «успіх», а `ConstraintViolationException` вилетить
   пізніше, з коміту. Коли аспект зовні, коміт відбувається всередині `joinPoint.proceed()`, і аспект бачить
   виняток.
4. **Помилки валідації.** Їх є два види:
   - **HTTP-запит з поганим тілом** відхиляє `@Valid` у контролері ще *до* виклику сервісу. Сервіс не викликався,
     тож рядка аудиту не буде, і це нормально. Варто написати про це у звіті.
   - **Валідація на рівні сервісу/сутності** — приклад вище (`providerService.create("bad", "", 0)`). Саме такий
     випадок перевіряй у тесті: після кроків 1–3 виняток має бути той самий, а рядок аудиту з
     `exception_type = jakarta.validation.ConstraintViolationException` — зберегтися.
   - Якщо захочеш додатково валідацію параметрів сервісів (`@Validated` на класі + `@NotBlank`/`@Positive` на
     параметрах), знай: `GlobalExceptionHandler` не обробляє `ConstraintViolationException`, через HTTP вона дасть
     `500`. Тоді додай обробник, який повертає `400`. Це необов'язково.
5. Прибери коментар `Part 2 of the assignment` з `AuditAspect`, коли закінчиш.

**Перевірка, що виняток не змінився:** HTTP-відповіді мають лишитися тими ж. Наприклад, дубль провайдера
(`POST /api/v1/providers` з існуючим `id`) як і раніше дає `409` з `type` = `duplicate-provider`. Існуючі тести
`*CrudIT` це вже частково перевіряють, тож після змін прожени `./mvnw verify`.

### Пункт 5. Інтеграційні тести

Створи `src/test/java/ukma/jpay/integration/AuditLogIT.java` з анотацією `@IntegrationTest` (PostgreSQL через
Testcontainers, як в інших `*IT`). Викликай **сервіси** (`ProviderService`, `MerchantService`, `PaymentService`),
а таблицю перевіряй SQL-запитом через `JdbcClient`, бо завдання вимагає перевірити саме таблицю `audit_log`.

```java
@IntegrationTest
class AuditLogIT {

    @Autowired ProviderService providers;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void cleanAuditLog() {
        jdbc.sql("DELETE FROM audit_log").update(); // контекст спільний з іншими IT, там теж пишуться рядки
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void successfulOperationIsAudited() {
        providers.create("audit-ok", "Audit OK", 5);

        Map<String, Object> row = jdbc.sql("SELECT * FROM audit_log WHERE action = 'PROVIDER_CREATE'")
                .query().singleRow();
        assertThat(row.get("username")).isEqualTo("admin");
        assertThat(row.get("exception_thrown")).isEqualTo(false);
        // ... method_name, arguments містить "audit-ok", result не null, occurred_at не null
    }
}
```

Що варто покрити (по тесту на пункт):

1. Успішна операція → один рядок: `username`, `action`, `method_name`, `arguments`, `result`, `exception_thrown = false`, `occurred_at`.
2. Бізнес-помилка (дубль провайдера `stripe`) → `assertThatThrownBy(...)` бачить **саме** `DuplicateProviderException`
   з тим самим повідомленням, а в таблиці є рядок з `exception_thrown = true`, `exception_type`, `result = null`.
3. Помилка в транзакційному методі, який уже щось записав у БД (наприклад `PaymentService.create` з валютою, яку
   не підтримує жоден провайдер) → бізнес-даних немає (rollback), а рядок аудиту є.
4. Помилка валідації (див. пункт 4.4) → рядок з `exception_thrown = true`.
5. Без входу (без `@WithMockUser`) → `username = 'anonymous'`.
6. Через HTTP: дубль провайдера через `MockMvc` → статус `409` не змінився, рядок аудиту є. Токен бери через
   `AuthTokens.bearer(mockMvc, "admin", "admin123")`, як в інших IT.

**Не став `@Transactional` на тестовий клас:** тоді весь тест іде в одній транзакції, яка відкочується, і ти не
побачиш реальної поведінки rollback.

### Пункт 6. Звіт і архів

**Звіт** — `docs/AUDIT_REPORT.md`, у стилі `docs/ACTUATOR_REPORT.md`. Що в ньому має бути:

1. Що додано: таблиця файлів (можна взяти з розділу 1 цього документа).
2. Код анотації і аспекту (основні фрагменти) + пояснення, як вирішено пункт 4.
3. Структура таблиці `audit_log`.
4. **Запити**, якими дивились журнал, і їх результати (скриншоти):
   ```sql
   SELECT id, occurred_at, username, action, method_name, exception_thrown
   FROM audit_log ORDER BY id;

   SELECT id, occurred_at, username, action, exception_type, exception_message
   FROM audit_log WHERE exception_thrown ORDER BY id;

   SELECT username, action, count(*) AS calls, round(avg(duration_ms), 1) AS avg_ms
   FROM audit_log GROUP BY username, action ORDER BY username, action;
   ```
5. **Приклади записів** таблиці: успішний, з бізнес-помилкою, з помилкою валідації, анонімний.
6. **Результати тестів**: скриншот `./mvnw verify` (рядок `Tests run … Failures: 0` і `BUILD SUCCESS`) і окремо `AuditLogIT`.

Як отримати реальні рядки для скриншотів:

```bash
cp .env.example .env            # і вписати свої паролі/секрет
docker compose up -d --build

TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"<JPAY_ADMIN_PASSWORD з .env>"}' | jq -r .token)

# успіх
curl -s -X POST localhost:8080/api/v1/providers -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"id":"demo-pay","name":"Demo Pay","priority":3}'
# бізнес-помилка (409)
curl -s -X POST localhost:8080/api/v1/providers -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"id":"stripe","name":"Again","priority":1}'

docker compose exec db psql -U jpay -d jpay -c "SELECT id, occurred_at, username, action, exception_thrown FROM audit_log ORDER BY id;"
```

Скриншоти клади в `docs/screenshots/`, нумерацію продовжуй з `20-…` (останній зараз `19-loggers-reset.png`).

**Архів**: `git archive --format=zip --output=JPay.zip HEAD`. Він бере лише закомічені файли, тобто без `target/`,
`.env`, `.idea` і `logs/`. Спершу закоміть усе, потім архівуй.

## 3. Чекліст перед здачею

- [ ] При бізнес-помилці і помилці валідації рядок в `audit_log` є, а виняток той самий
- [ ] Якщо запис аудиту падає, оригінальний виняток не підміняється (є `addSuppressed`)
- [ ] `AuditLogIT` проходить, `./mvnw verify` — `BUILD SUCCESS`
- [ ] `docs/AUDIT_REPORT.md` із запитами, прикладами рядків і скриншотами тестів
- [ ] `JPay.zip` зібраний з останнього коміту
