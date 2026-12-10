# Адмінка JPay (`/admin`): дизайн

Дата: 2026-12-10. Гілка: `worktree-admin-panel`.

## Навіщо

Зараз увесь персонал працює в одному інтерфейсі: верхня шапка з Payments, Merchants і Documents. Адмін бачить
там трохи більше: Users, кнопку «New merchant», колонку ключів API і панель Refund. Тому різниця між ролями
губиться: адмін ніби оператор з кількома зайвими кнопками.

Мета: дати адміну **окремий світ** під `/admin`. Токени, шрифти й компоненти лишаються з DESIGN.md, але оболонка
інша, і з першого погляду видно, що це панель керування системою, а не журнал оператора. Заразом адмінка дає UI
тому, що досі було тільки в REST API або тільки в базі.

## Що вирішили разом

1. **Склад (варіант C).** Overview, Payments із ручними виправленнями, Merchants, Providers, Users, Audit log.
2. **Адмінка як окремий світ зі своїми платежами.** Після входу адмін потрапляє на `/admin`. З інтерфейсу
   оператора прибираємо все адмінське. Через «Operator view» адмін бачить рівно те, що бачить оператор, плюс
   посилання назад в адмінку.
3. **Оболонка A.** Ліва бокова панель кольору Ink з темним лого й позначкою «Admin». Розділи згруповані так:
   Overview, Payments (з лічильником завислих), Audit log, а під підписом «Setup»: Merchants, Providers і Users.
   Унизу: хто ввійшов, «Operator view», «Change password» і «Log out». Макет:
   `.superpowers/brainstorm/*/content/admin-shell.html`.

## Цілі

- `/admin/**` доступний тільки ADMIN. Правило одне на весь префікс у `SecurityConfig` і ще раз `@PreAuthorize`
  на кожному контролері.
- В інтерфейсі оператора немає жодної адмінської дії.
- Будь-яку адмінську дію з REST API можна зробити й з UI, крім створення провайдера (див. «Чого не робимо»).
- Кожна зміна, як і зараз, іде через сервіси з `@AuditAction`, тож потрапляє в аудит.

## Чого не робимо

- Не послаблюємо доменні правила. Завершений платіж (SUCCEEDED, FAILED, REFUNDED) лишається незмінним навіть для
  адміна (коміт `024a8db`). Видалити можна тільки FAILED платіж. Мерчанта чи провайдера, на яких є платежі,
  видалити не можна.
- Не створюємо провайдерів з UI. Stripe і LiqPay прописані в коді (`PaymentProviderClient`), і рядок без клієнта
  нікуди б не маршрутизував. Створення лишається в API.
- Не робимо окремий CSS-файл, збірку чи JS-фреймворк. Один `app.css` (DESIGN.md §9.4).
- Не чіпаємо REST API, крім того, що сервісам додаються методи читання.

## Чого не можна допустити (провал, навіть якщо «працює»)

- Оператор бачить чи може викликати адмінську дію.
- Адмін може змінити історію завершеного платежу.
- Сторінки адмінки рвуть Modulith-межі (`ModularityTest`).
- Адмінка виглядає як окремий продукт: інші кольори, шрифти, тіні, градієнти.

## Як влаштовано

### Маршрути

| URL | Що | Модуль |
|---|---|---|
| `GET /admin` | Overview | новий `admin` |
| `GET /admin/payments` | журнал (ті самі фільтри, що в оператора) | `payments` |
| `GET /admin/payments/new`, `POST /admin/payments` | створити платіж вручну | `payments` |
| `GET /admin/payments/{id}` | картка платежу плюс інструменти адміна | `payments` |
| `POST /admin/payments/{id}/reference` | змінити номер замовлення (лише відкритий платіж) | `payments` |
| `POST /admin/payments/{id}/resolve` | Resolve by hand (як в оператора) | `payments` |
| `POST /admin/payments/{id}/refund` | refund (лише SUCCEEDED) | `payments` |
| `POST /admin/payments/{id}/delete` | видалити (лише FAILED) | `payments` |
| `POST /admin/payments/{id}/attempts` | додати спробу (лише відкритий) | `payments` |
| `POST /admin/payments/{id}/attempts/{aid}` | змінити результат спроби (лише відкритий) | `payments` |
| `POST /admin/payments/{id}/attempts/{aid}/delete` | видалити спробу (лише відкритий) | `payments` |
| `GET /admin/merchants` | мерчанти з ключами, кількістю платежів і діями | `payments` |
| `GET /admin/merchants/new`, `POST /admin/merchants` | створити | `payments` |
| `GET /admin/merchants/{id}/edit`, `POST /admin/merchants/{id}` | редагувати | `payments` |
| `POST /admin/merchants/{id}/api-key` | новий ключ | `payments` |
| `POST /admin/merchants/{id}/delete` | видалити (лише без платежів) | `payments` |
| `GET /admin/providers` | провайдери в порядку маршрутизації | `payments` |
| `GET /admin/providers/{id}/edit`, `POST /admin/providers/{id}` | назва і пріоритет | `payments` |
| `POST /admin/providers/{id}/delete` | лише провайдер без клієнта в коді | `payments` |
| `GET /admin/users` … | те, що зараз `/users/**` | `security` |
| `GET /admin/audit` | журнал аудиту з фільтрами | `audit` |

Старі адреси прибираємо: `/users/**`, `/merchants/new`, `POST /merchants`, `/merchants/*/api-key`,
`POST /payments/*/refund`.

Після входу: ADMIN іде на `/admin`, OPERATOR на `/payments`. `GET /` перенаправляє так само. Лого (DESIGN.md: «лого
завжди посилання на `/`») веде на `/`.

### Модулі (Spring Modulith)

Кожен модуль сам відповідає за свої сторінки, як і зараз (`analysis/web`, `payments/web/page`, `security`).

- **payments** → пакет `payments.web.admin`: `AdminPaymentPageController`, `AdminMerchantPageController`,
  `AdminProviderPageController`. Спільна логіка журналу й картки платежу (зведення, фільтри, маршрут, трек)
  переїжджає з `PaymentPageController` у компонент `PaymentLog` (`payments.web.page`). Ним користуються обидва
  контролери, тож розрахунки не дублюються. `ProviderCatalog` переїжджає в `payments.service` (публічний), бо він
  потрібен і сторінкам `payments`, і Overview.
- **security** → `UserPageController` переїжджає на `/admin/users`. Новий `RoleBasedLoginSuccessHandler` веде
  на `/admin` або `/payments`.
- **audit** → публічний сервіс читання `AuditTrail` (пошук з фільтрами й сторінками, останні записи, список дій
  і користувачів) і `audit.web.AuditPageController`. Людські назви дій лежать в `AuditActionLabels`.
- **scheduling** → публічний `SchedulingStatus`: для кожної фонової задачі опис, останній запуск (з `shedlock`
  для трьох задач під ShedLock), наступний запуск (з cron через `CronExpression`), останній знімок здоров'я
  провайдерів, останнє денне зведення, розмір черги повторів.
- **admin (новий)** → `AdminOverviewController` збирає дані з `payments::service`, `payments::domain`,
  `scheduling` і `audit`. Тут же `RouteMap`, геометрія схеми маршрутів, яку рахує Java, щоб її можна було
  протестувати. І бін `@adminNav` для лічильника завислих платежів у боковій панелі (шаблони звертаються до нього
  за іменем, як до `@ui`).

Логіка «завис чи ні» живе в одному місці, у домені: `Payment.stuckFor(now, threshold)`. Поріг той самий,
`jpay.scheduling.stale-monitor.threshold`. Для лічильника в боковій панелі є дешевий запит
`PaymentService.countStuck(threshold)`, щоб не вантажити всі платежі на кожній сторінці адмінки.

### Шаблони

- `fragments/admin.html`: `head(title)` (заголовок «… · JPay admin»), `rail(active)` і `flash`. Кожна сторінка
  адмінки: `<body class="admin">`, `<div class="admin-shell">`, бокова панель і `<main class="admin-main">`.
- `templates/admin/…`: `overview.html`, `payments/{list,detail,new}.html`, `merchants/{list,form}.html`,
  `providers/{list,form}.html`, `users/{list,form}.html` (перенесені), `audit/list.html`.
- Частини журналу й картки платежу, однакові для оператора й адміна, виносимо у фрагменти
  `payments/parts.html`: зведення, фільтри, таблиця, герой, трек, покупець, маршрут. Посилання в таблиці й
  фільтрах будуються від параметра `base` (`/payments` або `/admin/payments`).

### Overview (`/admin`)

1. Заголовок і одне речення: «JPay routes **2 merchants** through Stripe and LiqPay. In the last hour providers
   got **60 attempts** and turned down 2. [1 payment has waited over 30 min.]». Останнє речення бурштинове й веде на
   `/admin/payments?status=attention`. Друге речення з'являється лише тоді, коли вже є знімок здоров'я.
2. **Routes**: SVG-схема як у лого. Мерчанти (до 6, далі «+N more») → вузол «J» → провайдери в порядку
   пріоритету. Біля кожного провайдера: «1st choice», валюти, «2 of 42 failed» або «No attempts in the last hour»
   чи «Not checked yet». Посилання «Change provider order» веде на `/admin/providers`. `role="img"` з повним описом.
3. **Needs you**: до 3 завислих платежів (сума, мерчант, замовлення, скільки чекає, «Resolve by hand» → картка
   в адмінці) і посилання на решту. Якщо нічого немає: «Nothing needs you…».
4. **Background jobs**: усі 6 задач. Назва, що робить, останній запуск (або «Runs on every instance, not
   recorded» для задач без ShedLock), наступний запуск, останній результат (здоров'я, денне зведення, черга
   повторів).
5. **Latest changes**: 6 останніх записів аудиту (коли, хто, що) і посилання на журнал.

### Payments в адмінці

- Список як в оператора (ті самі фільтри й таблиця), плюс кнопка «New payment». Рядок веде на
  `/admin/payments/{id}`.
- Картка: ті самі герой, трек, покупець і маршрут. Відмінності:
  - статус: Resolve by hand (PROCESSING) і Refund (SUCCEEDED);
  - **Corrections**, картка, що залежить від статусу:
    - відкритий: поле номера замовлення з кнопкою «Save»;
    - FAILED: «Delete payment» (`btn-danger-outline` і `confirm`);
    - SUCCEEDED / REFUNDED: пояснення, що історія завершеного платежу не змінюється;
  - **Attempts** для відкритого платежу: біля кожної спроби вибір результату з «Save» і «Delete», внизу форма
    «Add attempt» (провайдер і результат). Підказка: «Changing an attempt doesn't change the payment's status. To
    settle a stuck payment, use Resolve by hand.» Для завершеного платежу спроби тільки для читання.
- «New payment»: мерчант, сума, валюта (з тих, що приймають провайдери), номер замовлення (optional). Після
  створення JPay одразу передає платіж провайдеру (як `POST /api/v1/payments`). Повідомлення: «Payment created
  and sent to Stripe. It stays processing until Stripe answers.»
- Помилки сервісу перетворюються на зрозумілі flash-повідомлення («This payment has ended, so its history can't
  be changed. Nothing was changed.»), а не на 500.

### Merchants, Providers, Users, Audit

- **Merchants**: таблиця з колонками Merchant, Currency, Providers, Payments (кількість), API key і діями (Edit,
  Delete лише за 0 платежів). Форма та сама, що зараз, у режимах «New» і «Edit». Картка нового ключа без змін.
  Сторінка оператора `/merchants` стає тільки для читання.
- **Providers**: таблиця в порядку маршрутизації: пріоритет («1st»), провайдер, валюти, кількість мерчантів,
  кількість платежів, «Edit». Здоров'я провайдерів показує лише Overview: інакше модулю `payments` довелося б
  залежати від `scheduling`. Над таблицею одне речення про те, що провайдери вбудовані в JPay. Форма
  редагування: назва і пріоритет («Lower numbers go first»).
- **Users**: без змін функціонально, нова адреса й оболонка.
- **Audit log**: фільтри (дія, хто, «Failed only»), застосовуються одразу (`filters.js`). Таблиця: When, Who,
  What (людська назва, код дрібно), Details (скорочені аргументи, повні в `<details>`), Outcome (пігулка
  DONE / FAILED з причиною). По 50 записів, «Newer» / «Older». Над таблицею: «Records older than 30 days are
  deleted every night at 03:00.» (з налаштувань).

### Інтерфейс оператора

- У шапці немає Users. Адмін бачить бейдж «admin» і кнопку «Admin panel».
- `/merchants`: без «New merchant» і ключів. `/payments/{id}`: без Refund.
- Порожній журнал «Add a merchant first»: для адміна посилання на `/admin/merchants/new`.
- 403: «This page is for administrators…», кнопка «Back to payments».

### Вигляд (DESIGN.md отримує розділ 6.17)

- Бокова панель 240 px, фон Ink `#0D2B22`, темне лого (його фон теж Ink, тож вони зливаються). Позначка «Admin»:
  пігулка з рамкою `#2C5A4B`. Пункти 40 px, текст `#C3D3CC`. Активний пункт має фон `#184437`, текст `#EAF5F0`
  і смугу Periwinkle `#8CA0FF` 3 px зліва (це «активний маршрут», як смуга в шапці оператора). Лічильник
  завислих платежів: бурштинова пігулка `#F6C27A` на Ink.
- Контент на `--bg`, без обмеження 1120 px (ширина 1280 px, бо таблиці аудиту й платежів широкі). Заголовок
  сторінки, як і всюди, h1 Sora плюс одне речення-зведення.
- Темна тема: панель лишається Ink, межа справа `--border`.
- До 960 px панель стає верхньою смугою: лого, позначка, горизонтальна навігація з прокруткою, справа «Log out».
- Нові класи в розділі `/* ---------- Admin panel ---------- */` в `app.css`: `.admin-shell`, `.rail…`,
  `.overview…`, `.route-map…`, `.jobs…`, `.audit…`, `.corrections…`, `.inline-form`.
- Моноширинний шрифт лише для сирих аргументів аудиту в розгорнутому `<details>` (технічні дані, як секрети).
  Це виняток, і він записується в DESIGN.md.

## Тести

- Оновити наявні: `RoleAccessIT`, `UserManagementIT`, `CheckoutFlowIT`, `MerchantCrudIT`, `StuckPaymentIT`,
  `MerchantUiIT` і page objects Playwright (вхід адміна → `/admin`), `PaymentPageHelpersTest`.
- Нові інтеграційні:
  - `AdminAccessIT`: оператор отримує 403 на кожній сторінці й дії `/admin/**`; адмін отримує 200; вхід веде за
    роллю; старі адреси більше не працюють;
  - `AdminPaymentPagesIT`: створити вручну, змінити номер, спроби додати, змінити й видалити, видалити FAILED,
    refund, завершений платіж відхиляє зміни;
  - `AdminMerchantPagesIT`, `AdminProviderPagesIT`, `AuditPageIT`, `AdminOverviewIT` (завислий платіж видно,
    задачі показані).
- Нові unit-тести: `RouteMap` (геометрія), `SchedulingStatus` (наступний запуск), `AuditActionLabels`,
  `Payment.stuckFor`.
- Playwright: адмін створює мерчанта через `/admin/merchants`, а оператор отримує 403 на `/admin`.
- `ModularityTest` має лишитися зеленим.

## Документація

DESIGN.md: розділи 6.1, 6.2, 6.12, 6.13, 6.16 і новий 6.17 «Адмінка». `docs/REPORT.md`, `docs/CHECKOUT_REPORT.md` і
`docs/DEPLOY_REPORT.md` там, де вони згадують `/users`, `/merchants/new` і refund.

## Що лишається будівельнику

Точні тексти дрібних підказок, розмітка фрагментів, порядок колонок там, де він не зафіксований вище, і обробка
рідкісних помилок. Усе це в межах DESIGN.md і тону наявних сторінок.
