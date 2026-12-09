# JPay: оплата покупцем (hosted checkout) — звіт

## 1. Хто що робить

| Хто | Що робить | Де |
|---|---|---|
| **Покупець** | Вводить картку й платить. Акаунта не має, бачить лише сторінку оплати. | `/pay/{token}` |
| **Сервер магазину (мерчант)** | Відкриває оплату своїм секретним ключем, відправляє покупця на посилання, потім питає результат. | `POST/GET /api/v1/checkout/sessions` |
| **JPay** | Створює платіж, приймає картку, обирає провайдера, переходить на наступного, якщо перший не відповідає. | `CheckoutService` |
| **Персонал (operator / admin)** | Дивиться журнал: який мерчант, який покупець, яка картка, який провайдер. Admin робить refund. | `/payments` |

Персонал платежі **не створює**: у справжній системі платіж починає магазин, а не співробітник платіжної платформи.
API `POST /api/v1/payments` для операторів лишився (інтеграції й тести), але в інтерфейсі форми більше немає.

## 2. Потік

```
Покупець          Демо-казино (/shop)             JPay                                Провайдер
   |  "Buy chips"      |                              |                                     |
   |------------------>|  POST /api/v1/checkout/sessions (Bearer jpay_sk_…)               |
   |                   |----------------------------->|  платіж INITIATED + посилання        |
   |                   |<-----------------------------|  { url: /pay/cs_… }                  |
   |  302 → /pay/cs_…  |                              |                                     |
   |<------------------|                              |                                     |
   |  картка ------------------------------------------>|  charge(card) ---------------------->|
   |                   |                              |<------------- approved / declined ---|
   |  "Payment complete", "Back to casino"            |                                     |
   |  /shop/return?payment_id=… ->|  GET /api/v1/checkout/sessions/{id}                     |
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
   кожному відкритті `/shop`, тому фішки з'являться, навіть якщо покупець закрив сторінку оплати.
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
- `/pay/**` і `/shop/**` відкриті без входу; `/shop/settings`, `POST /payments/*/refund`,
  `/merchants/*/api-key` — лише ADMIN (URL-правило + `@PreAuthorize`).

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

1. Запустити з профілем `demo` (`admin/admin123`). Демо-казино вже має ключ мерчанта «Vyshnia Casino».
2. `/shop`: у нового гравця вже є 500 фішок, можна одразу крутити автомат. Щоб докупити: каса → пачка
   «Stack» (500 фішок) → валюта USD → «Buy chips with JPay».
3. На сторінці оплати: спершу картка `…0002` (відмова, платіж чекає далі), потім `…0119` (Stripe не відповів,
   оплатив LiqPay).
4. «Back to Vyshnia Casino» → казино саме перевіряє оплату в JPay і додає фішки: «+500 chips paid with
   Visa •••• 0119». Можна крутити автомат («Spin for 10 chips»).
5. Увійти як `admin` → `/payments`: рядок з email і карткою покупця; на картці платежу маршрут
   «Stripe — Tried first, didn't answer», «LiqPay — Chosen: next to accept USD» і три спроби. Натиснути Refund.
   Потім оновити `/shop`: «−500 chips. Your payment was refunded…».
6. `/merchants` → «New key»: показ ключа один раз; вставити його на `/shop/settings`.

## 6. Файли

- API і домен: `CheckoutService(Impl)`, `CheckoutSessionController`, `CheckoutSession`, `CardDetails`,
  `CardSummary`, `ChargeResult`, `CheckoutSessionEntity`, `MerchantApiKeyEntity`, `MerchantApiKeyService`,
  `PaymentProviderClient.charge/refund`, `TestCards`, `PaymentService.refund`.
- Безпека: `ApiKeyAuthenticator`, `ApiKeyAuthenticationFilter`, `MerchantPrincipal`, правила в `SecurityConfig`.
- Сторінки: `CheckoutPageController`, `CheckoutForm`, `checkout/pay.html`, `checkout/missing.html`, `checkout.js`;
  журнал `payments/list.html`, `detail.html`; ключі в `merchants/list.html`.
- Демо-казино: модуль `ukma.jpay.demoshop` (не залежить від інших модулів, ходить у JPay по HTTP):
  `DemoShopController`, `JpayCheckoutClient`, `ChipPacks` (що продає каса), `ChipWallet` (фішки в базі,
  500 на старті), `Cashier` (питає JPay про покупки: оплачене додає один раз, повернене забирає), `PlayerCookie`, `SlotMachine` (три барабани, ставка 10, повертає ~93 %).
- Тести: `CheckoutFlowIT` (11 сценаріїв), `DemoCasinoIT` (4), `CardDetailsTest`, `SlotMachineTest`, `ChipPurchaseTest`, оновлені
  `RoleAccessIT`, `PaymentPersistenceIntegrationTest`.
