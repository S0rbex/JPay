# JPay: демо-дані й що на них показати

Профіль `demo` засіває базу з `demo-data.sql`. Кожен платіж показує один випадок логіки. Час рахується від запуску:
завислі платежі завжди завислі, відкриті посилання на оплату діють ще 45–58 хвилин, а платіж 02 за 25 хвилин теж стане
завислим. **Перед показом перезапустіть JPay**: база створиться заново, і все, що змінили під час проби, повернеться.

## 1. Запуск

```
docker compose -f compose.dev.yaml up -d                      # PostgreSQL
./mvnw spring-boot:run -Dspring-boot.run.profiles=demo        # JPay, http://localhost:8080
./mvnw -f casino/pom.xml spring-boot:run                      # казино, http://localhost:8082
```

Якщо порти 5432 і 8080 зайняті:

```
JPAY_DEV_DB_PORT=5434 docker compose -f compose.dev.yaml up -d
JPAY_DEV_DB_PORT=5434 SERVER_PORT=8081 ./mvnw spring-boot:run -Dspring-boot.run.profiles=demo
CASINO_JPAY_URL=http://localhost:8081 ./mvnw -f casino/pom.xml spring-boot:run
```

## 2. Акаунти

| Логін | Пароль | Що показує |
|---|---|---|
| `admin` | `admin123` | Адміністратор: refund, мерчанти, ключі, користувачі |
| `operator` | `operator123` | Оператор: журнал, завислі платежі, документи. Refund і `/users` недоступні |
| `iryna` | `Welcome2JPay2026` | Тимчасовий пароль: JPay не пускає далі, доки його не змінити |
| `maksym` | `operator123` | Вимкнений акаунт: правильний пароль не допомагає |

## 3. Мерчанти

Stripe (пріоритет 1) приймає USD і EUR, LiqPay (пріоритет 2) — UAH і USD.

| Мерчант | Провайдери | Що показує | API-ключ |
|---|---|---|---|
| Deep Stack Casino | Stripe, LiqPay | Усі три валюти. Для USD є запасний провайдер | `jpay_sk_demoShopKey_2026_onlyForLocalDemos` |
| Sova Books | LiqPay | Оплату в EUR відкрити не можна (422) | `jpay_sk_bookShopKey_2026_onlyForLocalDemos` |
| Nordlys Travel | Stripe | Оплату в UAH відкрити не можна (422) | `jpay_sk_tripShopKey_2026_onlyForLocalDemos` |
| Kavova Lavka | Stripe, LiqPay | Новий мерчант без ключа й платежів: кнопка «Create key» | — |

## 4. Платежі

ID платежу: `200000NN-0000-4000-8000-000000000000`, де `NN` — номер з таблиці.

| № | Замовлення | Статус | Що показує | Сторінка покупця |
|---|---|---|---|---|
| 01 | chips-7301, 20 USD | INITIATED | Покупець ще не платив | `/pay/cs_demo_open` |
| 02 | trip-2207, 320 EUR | PROCESSING | Stripe ще думає, це нормально. Відповідь приходить через webhook | — |
| 03 | chips-7288, 60 USD | INITIATED | Банк відмовив, можна спробувати іншу картку | `/pay/cs_demo_declined` |
| 04 | chips-7264, 18 EUR | INITIATED | Stripe не відповів, а EUR більше ніхто не приймає | `/pay/cs_demo_stripe_down` |
| 05 | chips-7190, 800 UAH | PROCESSING | **Завис** понад 2 години: LiqPay не повідомив результат | `/pay/cs_demo_stuck` |
| 06 | chips-7152, 20 USD | SUCCEEDED | Звичайна оплата. На ній зручно показати refund | `/pay/cs_demo_paid` |
| 07 | chips-7077, 5 USD | SUCCEEDED | **Failover**: Stripe не відповів, ту саму картку взяв LiqPay | `/pay/cs_demo_failover` |
| 08 | order-1307, 590 UAH | SUCCEEDED | На першій картці мало грошей, друга пройшла | `/pay/cs_demo_second_card` |
| 09 | trip-2184, 1 240 EUR | PROCESSING | **Завис** понад добу, створений через API | — |
| 10 | chips-6940, 60 USD | REFUNDED | Гроші повернули, далі змін немає | `/pay/cs_demo_refunded` |
| 11 | trip-2171, 480 EUR | SUCCEEDED | Був завислий, оператор закрив вручну і лишив пояснення | — |
| 12 | order-1291, 1 450 UAH | FAILED | Провайдер повідомив про невдачу. Статус остаточний | — |
| 13 | chips-6615, 5 EUR | INITIATED | Покупець не заплатив, посилання прострочене | `/pay/cs_demo_expired` |
| 14 | order-1284, 320 UAH | SUCCEEDED | Мерчант з одним провайдером | `/pay/cs_demo_books` |
| 15 | chips-6402, 2 400 UAH | SUCCEEDED | **Маршрут за валютою**: Stripe пропущено, бо він не приймає UAH | `/pay/cs_demo_hryvnia` |
| 16 | trip-2140, 2 150 EUR | SUCCEEDED | Велика оплата в EUR | `/pay/cs_demo_trip` |

## 5. Документи

На `/documents` п'ять прикладів: підтвердження з банку (до платежу 05), чек (до 08), рахунок без дати й оплати
(до 09), фото, яке не є платіжним документом, і файл, який не вдалося прочитати. **Це приклади, а не відповіді
моделі**: назви файлів починаються з `example-`, а на сторінці документа написано «Read by: demo example». Щоб AI
прочитав справжній файл, запустіть JPay з `ANTHROPIC_API_KEY`.

## 6. Сценарій показу

1. **Маршрут.** Увійти як `operator`, відкрити платежі 06, 15 і 07: перший провайдер підійшов, перший не приймає
   валюту, перший не відповів.
2. **Покупець.** Відкрити `/pay/cs_demo_declined`: там видно відмову банку. Заплатити карткою `4000 0000 0000 0119`
   (є у списку «Test mode»). У платежі 03 буде три спроби: відмова, Stripe не відповів, LiqPay прийняв.
3. **Немає запасного провайдера.** На `/pay/cs_demo_stripe_down` та сама картка `…0119` знову не пройде, бо для EUR є
   лише Stripe. Картка `4242 4242 4242 4242` пройде.
4. **Завислий платіж.** `operator` → «Needs attention» → платіж 05. У «Documents» є підтвердження з банку на ті самі
   800 UAH. Відповідь провайдера записати в «Resolve by hand»: платіж стане SUCCEEDED, а пояснення з іменем
   оператора лишиться у спробі.
5. **Webhook.** Провайдер відповідає на платіж 02 (адреса нижче для порту 8080):

   ```
   TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
          -d '{"username":"admin","password":"admin123"}' | jq -r .token)
   curl -i -X POST localhost:8080/api/v1/providers/stripe/webhook-events \
        -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
        -d '{"eventId":"demo-1","paymentId":"20000002-0000-4000-8000-000000000000","type":"PAYMENT_SUCCEEDED"}'
   ```

   Відповідь 202, платіж стає SUCCEEDED. Для платежу 12 (провайдер `liqpay`) такий самий запит дасть 409: FAILED
   остаточний.
6. **Refund.** Увійти як `admin`, відкрити платіж 06, натиснути Refund. В `operator` цієї кнопки немає.
7. **Чужі платежі.** Ключ книгарні бачить свій платіж 08 і не бачить платіж казино 15 (404):

   ```
   curl -i localhost:8080/api/v1/checkout/sessions/20000015-0000-4000-8000-000000000000 \
        -H 'Authorization: Bearer jpay_sk_bookShopKey_2026_onlyForLocalDemos'
   ```
8. **Увесь шлях.** Купити фішки в казино (`http://localhost:8082`), знайти цей платіж у JPay, зробити refund і
   оновити казино: фішки спишуться. Докладніше — у `CHECKOUT_REPORT.md`, розділ 5.

Логічність цих даних перевіряє `DemoDataIT`: провайдер приймає валюту платежу, остання спроба пояснює його статус,
усі сторінки відкриваються.
