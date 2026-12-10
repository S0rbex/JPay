# JPay: оплата покупцем (hosted checkout) — звіт

## 1. Хто що робить

| Хто | Що робить | Де |
|---|---|---|
| **Покупець** | Вводить картку й платить. Акаунта не має, бачить лише сторінку оплати. | `/pay/{token}` |
| **Сервер магазину (мерчант)** | Відкриває оплату своїм секретним ключем, відправляє покупця на посилання, потім питає результат. | `POST/GET /api/v1/checkout/sessions` |
| **JPay** | Створює платіж, приймає картку, обирає провайдера, переходить на наступного, якщо перший не відповідає. | `CheckoutService` |
| **Персонал (operator / admin)** | Дивиться журнал: який мерчант, який покупець, яка картка, який провайдер. Розв'язує платежі, що зависли в провайдера. Admin робить refund. | `/payments` |

Персонал платежі **не створює**: у справжній системі платіж починає магазин, а не співробітник платіжної платформи.
API `POST /api/v1/payments` лишився лише для адміністратора (ручне виправлення, інтеграційні тести), а в інтерфейсі
форми немає.

## 2. Потік

```
Покупець       Демо-казино (:8082, casino/)      JPay (:8080)                        Провайдер
   |  "Buy chips"      |                              |                                     |
   |------------------>|  POST /api/v1/checkout/sessions (Bearer jpay_sk_…)               |
   |                   |----------------------------->|  платіж INITIATED + посилання        |
   |                   |<-----------------------------|  { url: /pay/cs_… }                  |
   |  302 → /pay/cs_…  |                              |                                     |
   |<------------------|                              |                                     |
   |  картка ------------------------------------------>|  charge(card) ---------------------->|
   |                   |                              |<------------- approved / declined ---|
   |  "Payment complete", "Back to casino"            |                                     |
   |  :8082/return?payment_id=… ->|  GET /api/v1/checkout/sessions/{id}                     |
   |                   |----------------------------->|  { status: SUCCEEDED, card: "Visa •••• 4242" }
```

1. Магазин рахує суму сам і відкриває оплату: сума, валюта, номер замовлення, опис, `returnUrl`.
   Мерчант береться з ключа, а не з тіла запиту, тож магазин може брати гроші лише для себе.
2. JPay створює платіж `INITIATED` з першим провайдером, який приймає валюту, і `checkout_sessions` з
   випадковим токеном `cs_…` (192 біти). Посилання діє `jpay.checkout.ttl` (за замовчуванням 1 година).
3. Покупець платить на `/pay/{token}`. `CheckoutServiceImpl.pay`:
   - блокує рядок сесії (`PESSIMISTIC_WRITE`), тож два кліки «Pay» не спишуть гроші двічі;
   - перевіряє, що платіж ще `INITIATED` і посилання не прострочене;
   - пробує провайдерів мерчанта за пріоритетом, кожна спроба записується в `payment_attempts` з карткою
     («Visa •••• 0119») і причиною;
   - **провайдер не відповідає** (`ProviderUnavailable/Timeout/Rejected`) → спроба FAILED, пробуємо наступного;
   - **банк відмовив** → спроба FAILED з причиною, платіж лишається `INITIATED`, покупець може дати іншу картку;
   - **схвалено** → `INITIATED → PROCESSING → SUCCEEDED`, події `PaymentStatusChanged` (сповіщення мерчанта);
   - **прийнято в обробку** (HTTP-провайдер) → `PROCESSING`, результат прийде вебхуком.
4. Магазин не вірить редиректу (його можна підробити) і питає JPay API, чим закінчилось. Демо-казино робить це при
   кожному відкритті своєї сторінки, тому фішки з'являться, навіть якщо покупець закрив сторінку оплати.
5. **Refund:** адмін повертає гроші на `/payments/{id}`, платіж стає `REFUNDED`. Казино бачить це при наступному
   відкритті й забирає куплені фішки. Якщо частину вже програно, забирає скільки є, не нижче нуля.

## 3. Безпека

- **Ключ мерчанта** `jpay_sk_` + 256 випадкових бітів, як `sk_…` у Stripe. Показується один раз; у базі лише
  SHA-256 (`merchant_api_keys.key_hash`). Для такого довгого випадкового ключа повільний хеш (BCrypt) не потрібен.
  Новий ключ одразу скасовує старий.
- `ApiKeyAuthenticationFilter` в API-ланцюжку дає роль `ROLE_MERCHANT`. Вона **поза** ієрархією персоналу,
  тому ключ відкриває лише `/api/v1/checkout/**` і нічого більше (`GET /api/v1/payments` → 403).
  Токен персоналу на `/api/v1/checkout/**` теж 403. Мерчант бачить лише свої платежі (чужий → 404).
- **Картка (PCI DSS):** повний номер і CVC живуть лише в пам'яті під час `charge`. Зберігаються бренд, останні
  4 цифри, термін і ім'я. `CardDetails.toString()` і JSON (`@JsonValue`) дають «Visa •••• 4242», а
  `@AuditAction(recordArguments = false)` на `pay` не пише аргументи в аудит. Після помилки форми номер і CVC
  не повертаються в HTML. `CheckoutFlowIT.theFullCardNumberIsNeverStoredOrAudited` перевіряє, що номера немає
  в `audit_log`, `checkout_sessions`, `payment_attempts`.
- `/pay/**` відкритий без входу; refund (`POST /admin/payments/*/refund`) і API-ключі
  (`/admin/merchants/*/api-key`) — в адмінці, лише ADMIN
  (URL-правило + `@PreAuthorize`).
- **Посилання на оплату для браузера.** Мерчант у Docker кличе JPay за внутрішньою адресою `http://app:8080`, яку
  браузер не відкриє. Тому посилання `/pay/…` будується від `jpay.public-url` (`JPAY_PUBLIC_URL`, напр.
  `http://localhost:8080`), а без нього — від адреси, на яку прийшов запит мерчанта.

## 4. Тестові картки (mock-провайдери)

| Номер | Що станеться |
|---|---|
| 4242 4242 4242 4242 | Оплата проходить |
| 5555 5555 5555 4444 | Оплата проходить (Mastercard) |
| 4000 0000 0000 0002 | Банк відмовляє: «Your card was declined.» |
| 4000 0000 0000 9995 | Недостатньо коштів |
| 4000 0000 0000 0119 | Stripe «лежить», JPay переходить на LiqPay (для USD) |

Будь-який майбутній термін і будь-які 3 цифри CVC. На сторінці оплати є список «Test mode» — клік заповнює форму.

## 5. Як показати

Готові платежі в усіх статусах, тестові акаунти й повний сценарій показу — у `DEMO.md`.

1. Запустити два застосунки:
   - локально: JPay `./mvnw spring-boot:run -Dspring-boot.run.profiles=demo` (`admin/admin123`, порт 8080) і
     казино `./mvnw -f casino/pom.xml spring-boot:run` (порт 8082). Казино за замовчуванням має демо-ключ
     мерчанта «Deep Stack Casino», який засіває профіль `demo`;
   - або Docker: `docker compose up -d`, `./jpay create-admin`, у JPay створити мерчанта «Deep Stack Casino»
     (провайдери Stripe і LiqPay) → «New key» → записати ключ у `.env` як `CASINO_JPAY_API_KEY` →
     `docker compose up -d casino`.
2. `http://localhost:8082`: у нового гравця вже є 500 фішок, можна одразу крутити автомат. Щоб докупити: каса →
   пачка «Stack» (500 фішок) → валюта USD → «Buy chips with JPay».
3. На сторінці оплати: спершу картка `…0002` (відмова, платіж чекає далі), потім `…0119` (Stripe не відповів,
   оплатив LiqPay).
4. «Back to Deep Stack Casino» → казино саме перевіряє оплату в JPay і додає фішки: «+500 chips paid with
   Visa •••• 0119». Можна крутити автомат (кнопка «Spin», 10 фішок).
5. Увійти як `admin` → `/payments`: рядок з email і карткою покупця; на картці платежу маршрут
   «Stripe — Tried first, didn't answer», «LiqPay — Chosen: next to accept USD» і три спроби. Натиснути Refund.
   Потім оновити казино: «−500 chips. Your payment was refunded…».
6. Зупинити JPay (`docker compose stop app`): автомат у казино крутиться далі, а каса пише, що не може достукатися
   до JPay. Це два окремі сервіси.
7. `/merchants` → «New key»: показ ключа один раз; казино отримує його через `CASINO_JPAY_API_KEY`.

## 6. Файли

- API і домен: `CheckoutService(Impl)`, `CheckoutSessionController`, `CheckoutSession`, `CardDetails`,
  `CardSummary`, `ChargeResult`, `CheckoutSessionEntity`, `MerchantApiKeyEntity`, `MerchantApiKeyService`,
  `PaymentProviderClient.charge/refund`, `TestCards`, `PaymentService.refund`.
- Безпека: `ApiKeyAuthenticator`, `ApiKeyAuthenticationFilter`, `MerchantPrincipal`, правила в `SecurityConfig`.
- Сторінки: `CheckoutPageController`, `CheckoutForm`, `checkout/pay.html`, `checkout/missing.html`, `checkout.js`;
  журнал `payments/list.html`, `detail.html`; ключі в `merchants/list.html`.
- Демо-казино: окремий застосунок `casino/` (пакет `ukma.casino`, свій `pom.xml`, `Dockerfile`, порт 8082; ходить у
  JPay лише по HTTP): `CasinoController`, `JpayClient`, `ChipPacks` (що продає каса), `ChipWallet` (фішки в пам'яті,
  500 на старті), `Cashier` (питає JPay про покупки: оплачене додає один раз, повернене забирає), `PlayerCookie`,
  `CrossSiteGuard`, `SlotMachine` (три барабани з 9 тех-символів, ставка 10, безкоштовні спіни за три DEPLOY, повертає ~93 %).
- Тести JPay: `CheckoutFlowIT` (11 сценаріїв), `CheckoutSessionLinkTest`, `CardDetailsTest`, оновлені `RoleAccessIT`,
  `PaymentPersistenceIntegrationTest`. Тести казино (`./mvnw -f casino/pom.xml test`): `CasinoFlowTest` (казино
  проти фальшивого JPay по справжньому HTTP), `SlotMachineTest`, `ChipPurchaseTest`.
