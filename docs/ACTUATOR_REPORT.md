# JPay: захист Actuator і динамічне логування — звіт

## 1. Що додано

- Залежність `spring-boot-starter-actuator` (`pom.xml`).
- Окремий ланцюжок фільтрів `actuatorSecurityFilterChain` з `@Order(0)` у `SecurityConfig.java`. Він спрацьовує раніше
  за ланцюжки бізнес-API (`/api/**`, `@Order(1)`) і веб-інтерфейсу (`@Order(2)`) і обробляє лише шляхи Actuator
  (`EndpointRequest.toAnyEndpoint()`).
- Інтеграційний тест `ActuatorSecurityIT` перевіряє правила доступу.

## 2. Конфігурація безпеки

### Відкриті ендпоінти (`application.properties`)

```properties
management.endpoints.web.exposure.include=health,info,loggers,metrics
management.endpoint.health.show-details=when-authorized
management.endpoint.health.roles=ADMIN
management.endpoint.health.probes.enabled=true
management.info.env.enabled=true
info.app.name=JPay
info.app.version=@project.version@
```

`env`, `beans`, `heapdump`, `shutdown` та інші назовні не відкриті: вони показують секрети або дають керування процесом.

### Правила доступу (`SecurityConfig.actuatorSecurityFilterChain`)

```java
http
        .securityMatcher(EndpointRequest.toAnyEndpoint())
        .csrf(AbstractHttpConfigurer::disable)
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .exceptionHandling(...)
        .authorizeHttpRequests(auth -> auth
                .requestMatchers(EndpointRequest.to("health", "info")).permitAll()
                .anyRequest().hasRole("ADMIN")
        )
        .httpBasic(basic -> basic.authenticationEntryPoint(authenticationEntryPoint))
        .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
```

| Ендпоінт | Доступ | Навіщо |
|---|---|---|
| `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness` | усім | перевірки здоров'я для Docker, балансувальника, моніторингу |
| `/actuator/info` | усім | назва і версія застосунку |
| `/actuator/loggers`, `/actuator/metrics` | лише `ROLE_ADMIN` | керування рівнями логування, метрики |
| `/api/v1/**` (бізнес-API) | JWT, правила ролей без змін | |

- Анонімний `/actuator/health` повертає лише `{"status":"UP"}`. Деталі (БД, диск) бачить тільки адміністратор
  (`show-details=when-authorized` + `roles=ADMIN`).
- Аутентифікація: HTTP Basic (`curl -u admin:пароль`) або той самий JWT, що й для API (`Authorization: Bearer ...`).
- Помилки повертаються у форматі Problem Details: 401 без облікових даних або з неправильними, 403 для ролі `USER`.

### Адміністратор

Користувач `admin` з роллю `ROLE_ADMIN` створюється під час старту (`SecurityDataInitializer`). Пароль береться з
`jpay.security.admin-password`: локально `admin123`, у Docker його задає змінна `JPAY_ADMIN_PASSWORD` з `.env`.
Користувач `user` (`ROLE_USER`) службових ендпоінтів не бачить.

## 3. Перевірка блокування

Застосунок запущено (`java -jar target/JPay-0.0.1-SNAPSHOT.jar --server.port=8081`):

```
$ curl -s -w '  -> HTTP %{http_code}' http://localhost:8081/actuator/health
{"groups":["liveness","readiness"],"status":"UP"}  -> HTTP 200

$ curl -s -w '  -> HTTP %{http_code}' http://localhost:8081/actuator/health/liveness
{"status":"UP"}  -> HTTP 200

$ curl -s -w '  -> HTTP %{http_code}' http://localhost:8081/actuator/info
{"app":{"name":"JPay","version":"0.0.1-SNAPSHOT"}}  -> HTTP 200

$ curl -s -w '  -> HTTP %{http_code}' http://localhost:8081/actuator/loggers
{"detail":"Full authentication is required to access this resource","instance":"/actuator/loggers","status":401,"title":"Unauthorized","type":"urn:jpay:problem:unauthorized"}  -> HTTP 401

$ curl -s -w '  -> HTTP %{http_code}' http://localhost:8081/actuator/metrics
{"detail":"Full authentication is required to access this resource","instance":"/actuator/metrics","status":401,"title":"Unauthorized","type":"urn:jpay:problem:unauthorized"}  -> HTTP 401

$ curl -s -w '  -> HTTP %{http_code}' -u admin:wrong http://localhost:8081/actuator/loggers
{"detail":"Bad credentials","instance":"/actuator/loggers","status":401,"title":"Unauthorized","type":"urn:jpay:problem:unauthorized"}  -> HTTP 401

$ curl -s -w '  -> HTTP %{http_code}' -u user:user123 http://localhost:8081/actuator/loggers
{"detail":"Access Denied","instance":"/actuator/loggers","status":403,"title":"Forbidden","type":"urn:jpay:problem:forbidden"}  -> HTTP 403

$ curl -s -w '  -> HTTP %{http_code}' -H "Authorization: Bearer $TOKEN_USER" http://localhost:8081/actuator/metrics
{"detail":"Access Denied","instance":"/actuator/metrics","status":403,"title":"Forbidden","type":"urn:jpay:problem:forbidden"}  -> HTTP 403

$ curl -s -o /dev/null -w '  -> HTTP %{http_code}' -u admin:admin123 http://localhost:8081/actuator/loggers
  -> HTTP 200

$ curl -s -o /dev/null -w '  -> HTTP %{http_code}' -H "Authorization: Bearer $TOKEN_ADMIN" http://localhost:8081/actuator/metrics
  -> HTTP 200

$ curl -s -w '  -> HTTP %{http_code}' -u admin:admin123 http://localhost:8081/actuator/health
{"components":{"db":{"details":{"database":"H2","validationQuery":"isValid()"},"status":"UP"},"diskSpace":{...},"livenessState":{"status":"UP"},"ping":{"status":"UP"},"readinessState":{"status":"UP"},...},"status":"UP"}  -> HTTP 200

$ curl -s -w '  -> HTTP %{http_code}' http://localhost:8081/api/v1/merchants
{"detail":"Full authentication is required to access this resource","instance":"/api/v1/merchants","status":401,"title":"Unauthorized","type":"urn:jpay:problem:unauthorized"}  -> HTTP 401
```

| Перевірка | Очікується | Результат |
|---|---|---|
| `health`, `liveness`, `info` без входу | 200 | 200 |
| `health` без входу не показує деталей | лише `status` | лише `status` |
| `loggers`, `metrics` без входу | 401 | 401 |
| неправильний пароль admin | 401 | 401 |
| `loggers`, `metrics` від `user` (Basic і JWT) | 403 | 403 |
| `loggers`, `metrics` від `admin` (Basic і JWT) | 200 | 200 |
| `health` від `admin` | деталі `db`, `diskSpace` | так |
| бізнес-API без токена | 401 | 401 |

Автоматично ті самі правила перевіряє `ActuatorSecurityIT` (6 тестів). Повний `./mvnw verify`: 96 модульних і
53 інтеграційних тести, 0 збоїв.

## 4. Сценарій динамічної зміни рівня логування

Мета: увімкнути детальне логування модуля платежів (`ukma.jpay.payments`) на працюючому застосунку через
`/actuator/loggers`, без зміни конфігурації і без перезапуску, а потім повернути рівень назад.

### 4.1. Діагностичні повідомлення

До цього в коді не було жодного `log.debug`, тож перемикання на DEBUG нічого б не показало. У
`PaymentServiceImpl.create(...)` додано логер і три повідомлення рівня DEBUG:

```java
private static final Logger log = LoggerFactory.getLogger(PaymentServiceImpl.class);

log.debug("Creating payment: merchantId={}, amount={} {}, reference={}",
        merchantId, amount, currency, merchantReference);                       // вхід у метод
log.debug("Selected provider {} for currency {} (enabled for merchant: {})",
        provider.providerId(), currency, enabledProviderIds);                   // вибір провайдера
log.debug("Payment saved: id={}, status={}, provider={}",
        processing.id(), processing.status(), processing.providerId());         // після збереження
```

Логер `ukma.jpay.payments.service.PaymentServiceImpl` дочірній до `ukma.jpay.payments`, тому успадковує рівень,
заданий для пакета. Кореневий рівень у `logback-spring.xml` — INFO, тож у звичайному режимі ці рядки не пишуться.

### 4.2. Запуск

```
$ ./mvnw package
$ java -jar target/JPay-0.0.1-SNAPSHOT.jar --server.port=8081 --spring.profiles.active=demo
```

Профіль `demo` додає тестових мерчантів (`demo-data.sql`). Без нього база порожня і `POST /api/v1/payments`
повертає 404 «Merchant not found». Платежі створюються через API з JWT адміністратора:

```
$ TOKEN=$(curl -s -X POST localhost:8081/api/v1/auth/login -H 'Content-Type: application/json' \
       -d '{"username":"admin","password":"admin123"}' | jq -r .token)
```

Весь сценарій виконано на одному процесі (PID 8599): у журналі один рядок `Starting JPayApplication`, перезапусків
не було.

### 4.3. Стан «до»: INFO

```
$ curl -s -u admin:admin123 localhost:8081/actuator/loggers/ukma.jpay.payments
{"effectiveLevel":"INFO"}

$ curl -s -w '  -> HTTP %{http_code}' -X POST localhost:8081/api/v1/payments \
       -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
       -d '{"merchantId":"10000000-0000-0000-0000-000000000001","amount":42.50,"currency":"USD","merchantReference":"demo-before-debug"}'
{"id":"6202af00-8b23-423b-99c1-4fb3e2c280b4","status":"PROCESSING","amount":42.50,"currency":"USD","merchantReference":"demo-before-debug","providerId":"stripe","createdAt":"2026-11-28T20:59:33.277564Z"}  -> HTTP 201
```

Консоль застосунку (і `logs/jpay.log`) — лише рядки INFO, DEBUG немає:

```
2026-11-28T22:59:33.287+02:00  INFO [http-nio-8081-exec-4] u.j.p.provider.StripeMockProviderClient  : Submitting payment 6202af00-8b23-423b-99c1-4fb3e2c280b4 (42.50 USD) to stripe
2026-11-28T22:59:33.303+02:00  INFO [task-1] u.j.n.MerchantNotificationListener       : notify merchant: payment 6202af00-8b23-423b-99c1-4fb3e2c280b4 INITIATED -> PROCESSING
```

![Стан до: INFO, без DEBUG](screenshots/14-loggers-before.png)

### 4.4. Перемикання на DEBUG без перезапуску

```
$ curl -i -u admin:admin123 -X POST localhost:8081/actuator/loggers/ukma.jpay.payments \
       -H 'Content-Type: application/json' -d '{"configuredLevel":"DEBUG"}'
HTTP/1.1 204

$ curl -s -u admin:admin123 localhost:8081/actuator/loggers/ukma.jpay.payments
{"configuredLevel":"DEBUG","effectiveLevel":"DEBUG"}

$ curl -s -u admin:admin123 localhost:8081/actuator/loggers/ukma.jpay.payments.service.PaymentServiceImpl
{"effectiveLevel":"DEBUG"}
```

Останній запит показує, що дочірній логер сервісу успадкував новий рівень.

![POST loggers: 204 і повторний GET](screenshots/15-loggers-set-debug.png)

### 4.5. Стан «після»: DEBUG-рядки в консолі і в `logs/jpay.log`

Той самий запит на створення платежу (`merchantReference":"demo-with-debug"`) → `HTTP 201`. У консолі з'явилися
три рядки DEBUG між звичайними INFO:

```
2026-11-28T22:59:42.577+02:00 DEBUG [http-nio-8081-exec-4] u.j.payments.service.PaymentServiceImpl  : Creating payment: merchantId=10000000-0000-0000-0000-000000000001, amount=42.50 USD, reference=demo-with-debug
2026-11-28T22:59:42.579+02:00 DEBUG [http-nio-8081-exec-4] u.j.payments.service.PaymentServiceImpl  : Selected provider stripe for currency USD (enabled for merchant: [stripe, liqpay])
2026-11-28T22:59:42.580+02:00  INFO [http-nio-8081-exec-4] u.j.p.provider.StripeMockProviderClient  : Submitting payment 02133d25-2394-49e3-bc44-7a91c56ce720 (42.50 USD) to stripe
2026-11-28T22:59:42.580+02:00 DEBUG [http-nio-8081-exec-4] u.j.payments.service.PaymentServiceImpl  : Payment saved: id=02133d25-2394-49e3-bc44-7a91c56ce720, status=PROCESSING, provider=stripe
2026-11-28T22:59:42.583+02:00  INFO [task-2] u.j.n.MerchantNotificationListener       : notify merchant: payment 02133d25-2394-49e3-bc44-7a91c56ce720 INITIATED -> PROCESSING
```

![Консоль застосунку з DEBUG-рядками](screenshots/16-debug-console.png)

Ті самі рядки записано у файл `logs/jpay.log` (файловий апендер `FILE` з `logback-spring.xml`):

```
$ grep -c DEBUG logs/jpay.log
3
```

![logs/jpay.log з DEBUG-рядками](screenshots/17-debug-jpay-log.png)

### 4.6. Захист: змінити рівень може лише адміністратор

```
$ curl -s -w '  -> HTTP %{http_code}' -X POST localhost:8081/actuator/loggers/ukma.jpay.payments \
       -H 'Content-Type: application/json' -d '{"configuredLevel":"TRACE"}'
{"detail":"Full authentication is required to access this resource","instance":"/actuator/loggers/ukma.jpay.payments","status":401,"title":"Unauthorized","type":"urn:jpay:problem:unauthorized"}  -> HTTP 401

$ curl -s -w '  -> HTTP %{http_code}' -u user:user123 -X POST localhost:8081/actuator/loggers/ukma.jpay.payments \
       -H 'Content-Type: application/json' -d '{"configuredLevel":"TRACE"}'
{"detail":"Access Denied","instance":"/actuator/loggers/ukma.jpay.payments","status":403,"title":"Forbidden","type":"urn:jpay:problem:forbidden"}  -> HTTP 403

$ curl -s -u admin:admin123 localhost:8081/actuator/loggers/ukma.jpay.payments
{"configuredLevel":"DEBUG","effectiveLevel":"DEBUG"}
```

У відхилених запитах передано `TRACE`, щоб було видно: рівень лишився `DEBUG`, тобто запит без прав нічого не змінив.

![401 без входу, 403 для user](screenshots/18-loggers-protection.png)

### 4.7. Повернення рівня

```
$ curl -i -u admin:admin123 -X POST localhost:8081/actuator/loggers/ukma.jpay.payments \
       -H 'Content-Type: application/json' -d '{"configuredLevel":null}'
HTTP/1.1 204

$ curl -s -u admin:admin123 localhost:8081/actuator/loggers/ukma.jpay.payments
{"effectiveLevel":"INFO"}
```

`null` знімає явно заданий рівень, і логер знову успадковує INFO від кореневого. Наступний платіж
(`demo-after-reset`, `HTTP 201`) дає в консолі лише два рядки INFO, кількість DEBUG у `logs/jpay.log` лишилася 3.

![Рівень повернуто, DEBUG-рядків немає](screenshots/19-loggers-reset.png)

### 4.8. Підсумок

| Крок | Очікується | Результат |
|---|---|---|
| GET `loggers/ukma.jpay.payments` на старті | `effectiveLevel: INFO` | INFO |
| платіж на INFO | DEBUG-рядків немає | немає |
| POST `configuredLevel: DEBUG` від admin | 204 | 204 |
| повторний GET | DEBUG | DEBUG (і в дочірнього `PaymentServiceImpl`) |
| платіж на DEBUG | DEBUG у консолі та `logs/jpay.log` | 3 рядки в обох |
| POST без облікових даних | 401 | 401, рівень не змінився |
| POST від `user` | 403 | 403, рівень не змінився |
| POST `configuredLevel: null` | 204, знову INFO | 204, INFO |
| платіж після повернення | DEBUG-рядків немає | немає |
| перезапуск застосунку | не потрібен | один процес (PID 8599) на весь сценарій |

Рівень, заданий через `/actuator/loggers`, зберігається лише в пам'яті: після перезапуску знову діє конфігурація з
`logback-spring.xml`. Це зручно для короткої діагностики на робочому сервері, а доступ лише для `ROLE_ADMIN` не дає
стороннім увімкнути докладне логування й засмічувати журнал.

Знімки екрана — термінальний вивід, записаний під час прогону сценарію: верхня панель — команди `curl`, нижня — консоль
застосунку.
