# JPay: ролі, вхід і сторінки помилок — звіт

## 1. Два ланцюги безпеки (`SecurityConfig`)

| | `apiSecurityFilterChain` (`@Order(1)`) | `webSecurityFilterChain` (`@Order(2)`) |
|---|---|---|
| Охоплює | `/api/**` | усе інше (сторінки) |
| Автентифікація | JWT персоналу (`JwtAuthenticationFilter`) або секретний ключ мерчанта `jpay_sk_…` (`ApiKeyAuthenticationFilter`) | форма входу `/login` |
| Стан | stateless, без сесії | сесія (`JSESSIONID`) |
| CSRF | вимкнено | увімкнено (токен у формах через `th:action`) |
| Помилки | JSON: `CustomAuthenticationEntryPoint`, `CustomAccessDeniedHandler` | редирект на `/login`; 403/404 → `templates/error/*.html` |
| Відкриті шляхи | `/api/v1/auth/**` | `/css/**`, `/img/**`, `/fonts/**`, `/js/**`, `/error`, `/login`, `/password/change`, сторінка оплати `/pay/**` |

Чому так: API викликають клієнти без браузера з токеном, тому сесія і CSRF там не потрібні. Браузерні сторінки
працюють із сесією, тому для них CSRF обов'язковий.

## 2. Ролі

Дві ролі персоналу зберігаються в таблиці `users`. Вони ієрархічні (`SecurityConfig.roleHierarchy`):
`ADMIN > OPERATOR`, тобто адміністратор має всі права оператора. `JpaUserDetailsService` завантажує
користувача за логіном і віддає його роль як `GrantedAuthority`. Обидва ланцюги використовують той самий
`UserDetailsService`.

| Можливість | OPERATOR | ADMIN |
|---|---|---|
| Читати все: `GET /api/**`, сторінки `/payments`, `/merchants`, `/documents` | так | так |
| Розв'язати завислий платіж (`PROCESSING`): сторінка платежу або `POST /api/v1/payments/{id}/resolution` | так | так |
| Завантажити документ на AI-аналіз: `/documents` або `POST /api/v1/analyses` | так | так |
| Через API: створити платіж вручну, змінити його `merchantReference`, записати або виправити спробу | ні (403) | так |
| Refund у журналі платежів, API-ключі мерчантів, налаштування демо-магазину | ні (403) | так |
| Мерчанти й провайдери: створити, змінити, видалити (API і `/merchants/new`) | ні (403) | так |
| Видалити невдалий платіж або спробу незавершеного | ні (403) | так |
| Вебхук провайдера (імітація, поки немає підпису провайдера) | ні (403) | так |
| Користувачі `/users`, Actuator (крім `health`, `info`) | ні (403) | так |

Завершений платіж (`SUCCEEDED`, `FAILED`, `REFUNDED`) — це історія: змінити його `merchantReference` чи спроби не може
ніхто, навіть `ADMIN` (409 `payment-settled`). Видалити можна лише `FAILED` платіж цілком.

Мерчант мусить мати хоча б одного провайдера, який приймає його валюту (422 `unsupported-currency`, у формі — помилка
біля провайдерів).

У вебінтерфейсі платежі не створюють: їх створює покупець на сторінці оплати (див. `CHECKOUT_REPORT.md`).
Тому ручне створення платежу й правка спроб — це виправлення історії, і вони лише в адміністратора. Спроби — це
запис JPay про те, що відповів провайдер, тож оператор їх не переписує.
Окрема роль `ROLE_MERCHANT` (ключ магазину) стоїть поза ієрархією й відкриває лише `/api/v1/checkout/**`.

Правила API зібрані в одному місці, `apiSecurityFilterChain`. Усе, що не дозволено явно, доступне лише `ADMIN`,
тож новий ендпоінт закритий, доки хтось свідомо не відкриє його ширше.

### Що робить оператор

Оператор стежить за платежами й розбирає проблемні. Після входу персонал потрапляє на `/payments`.

- **Needs attention** (`/payments?status=attention`) — платежі в `PROCESSING` довше за
  `jpay.scheduling.stale-monitor.threshold` (типово 30 хв). Той самий поріг, про який `StalePaymentMonitorJob`
  пише в лог, тепер видно й у журналі. Зведення над таблицею веде на цей фільтр.
- **Resolve by hand** на сторінці такого платежу (або `POST /api/v1/payments/{id}/resolution` з
  `{"outcome": "SUCCEEDED" | "FAILED", "note": "…"}`). Потрібно, коли повідомлення провайдера загубилось:
  оператор перевіряє платіж у кабінеті провайдера й записує відповідь. `PaymentService.resolve` робить те саме,
  що й повідомлення провайдера: змінює статус (CAS з `PROCESSING`), закриває останню спробу, публікує
  `PaymentStatusChanged` (мерчант дізнається). Примітку з іменем отримує спроба («Resolved by operator: ticket
  4411»), а аудит записує `PAYMENT_RESOLVE` з тим, хто і чому. Лише для `PROCESSING`: інакше 409
  `payment-not-processing` (і коли провайдер устиг відповісти першим). Платіж, позначений `FAILED`, далі
  поводиться як будь-який невдалий, наприклад потрапляє в чергу повторів `FailedPaymentRetrySweepJob`.
- **Documents** (`/documents`) — сторінка для `/api/v1/analyses`: завантажити фото чека чи рахунку, побачити, що
  прочитав AI, переглянути історію (див. `AI_REPORT.md`).

### Облікові записи

- Паролів у конфігурації немає. Першого адміністратора створюють на сервері командою `./jpay create-admin`
  (`CreateAdminCommand`): вона питає логін і пароль у терміналі без відлуння, тож пароль не потрапляє ні в лог,
  ні в `.env`, ні в історію команд. Право запустити команду на сервері і є доказом повноважень.
- `./jpay create-admin --reset` задає новий пароль адміністратору (наприклад, забутий) і вмикає акаунт.
  Команда працює в окремому процесі, тому вже відкриті сесії й токени цього адміністратора на сервері діють,
  доки не спливуть (сесія — до тайм-ауту, JWT — до 24 годин).
- Команда запускає той самий застосунок без вебсервера, фонових джоб і змін схеми БД
  (`JPayApplication.runCommand`), тому не заважає запущеному серверу. Без Docker:
  `java -jar target/JPay-0.0.1-SNAPSHOT.jar create-admin`.
- Поки адміністратора немає, сторінка входу показує, яку команду виконати, а сервер нагадує про це в лозі
  (без жодних секретів).
- Інших користувачів створює адміністратор на `/users`. Система генерує тимчасовий пароль, показує його один
  раз, і власник має змінити його при першому вході: форма входу веде на `/password/change`, а API відповідає
  403 `password-change-required`. Там само адміністратор скидає пароль і вимикає акаунт.
  Себе вимкнути не можна, останнього активного адміністратора теж.
- Вимкнення або скидання пароля одразу завершує веб-сесії користувача (`SessionRegistry`), а його JWT перестає
  діяти (`JwtAuthenticationFilter` щоразу перевіряє стан акаунта).
- Паролі не потрапляють в аудит: `@AuditAction(recordArguments = false / recordResult = false)`.
- Для локальних демо профіль `demo` задає `admin/admin123` і додає `operator/operator123`.

## 3. Подвійна перевірка

1. **Інтерфейс (`sec:authorize`)**: кнопка «New merchant» у `merchants/list.html`, пункт у навігації
   `fragments/layout.html` і бейдж ролі показуються за `hasRole('ADMIN')`. Це лише зручність: хто не має прав,
   просто не бачить елемент.
2. **Сервер**: це справжній захист, бо запит можна надіслати й без кнопки.
   - У `webSecurityFilterChain`: `/merchants/new` і `POST /merchants` → `hasRole("ADMIN")`.
   - `@PreAuthorize("hasRole('ADMIN')")` на `createForm` і `create` у `MerchantPageController`
     (другий рівень, діє, навіть якщо правило в ланцюгу зміниться).
   - REST: правила в `apiSecurityFilterChain` (див. таблицю вище).

Перевірено вручну: `user` на `/merchants/new` отримує сторінку 403. `POST /merchants` від `user`
(з коректним CSRF-токеном, через `fetch`) теж повертає 403.

## 4. Що змінено

- `security/LoginPageController` — `GET /login` → шаблон `login`.
- `templates/login.html` — форма входу, повідомлення `?error` і `?logout`.
- `SecurityConfig` — `loginPage("/login")`, правила `hasRole("ADMIN")`.
- `templates/error/403.html`, `templates/error/404.html` — з тими самими фрагментами й посиланням на список мерчантів.
- `fragments/layout.html`, `merchants/list.html` — `sec:authorize`, бейдж ролі; `app.css` — стилі бейджа.
- `MerchantPageController` — `@PreAuthorize` на `createForm` і `create`.

## 5. Знімки екрана (`docs/screenshots/`)

| Сторінка | Файл |
|---|---|
| Помилка входу | `01-login-error.jpg` |
| Сторінка входу після виходу (`?logout`) | `02-login-logout.jpg` |
| Список під admin (з кнопкою) | `03-list-admin.jpg` |
| Список під user (без кнопки) | `04-list-user.jpg` |
| Форма з помилками валідації | `05-form-validation.jpg` |
| Повідомлення після створення мерчанта | `06-created-message.jpg` |
| 403 під user | `07-403-user.jpg` |
| 404 | `08-404.jpg` |

![Помилка входу](screenshots/01-login-error.jpg)
![Вихід](screenshots/02-login-logout.jpg)
![Список admin](screenshots/03-list-admin.jpg)
![Список user](screenshots/04-list-user.jpg)
![Валідація](screenshots/05-form-validation.jpg)
![Створено](screenshots/06-created-message.jpg)
![403](screenshots/07-403-user.jpg)
![404](screenshots/08-404.jpg)
