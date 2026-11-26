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

> TODO: заповнює другий учасник команди (команди, вивід консолі до/після, знімки екрана).
