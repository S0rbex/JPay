-- Demo data for the demo profile. Every payment below shows one case of JPay's logic; docs/DEMO.md lists them and
-- how to show each one. Times count back from the start of the application, so "stuck" payments are always stuck and
-- open checkout links always work for the first hour: restart JPay to get a fresh set.

-- ---------- Merchants: what each one's providers allow ----------
-- Stripe takes USD and EUR, LiqPay takes UAH and USD.
INSERT INTO merchants (id, name, contact_email, default_currency) VALUES
-- Both providers: any of the three currencies, and USD has a second provider to fall back on.
('10000000-0000-0000-0000-000000000001', 'Deep Stack Casino', 'cashier@deepstack.example', 'USD'),
-- LiqPay only: hryvnias.
('10000000-0000-0000-0000-000000000002', 'Sova Books', 'orders@sovabooks.example', 'UAH'),
-- Stripe only: euros.
('10000000-0000-0000-0000-000000000003', 'Nordlys Travel', 'billing@nordlys.example', 'EUR'),
-- Just registered: no API key and no payments yet.
('10000000-0000-0000-0000-000000000004', 'Kavova Lavka', 'hello@kavovalavka.example', 'UAH');

INSERT INTO merchant_providers (merchant_id, provider_id) VALUES
('10000000-0000-0000-0000-000000000001', 'stripe'),
('10000000-0000-0000-0000-000000000001', 'liqpay'),
('10000000-0000-0000-0000-000000000002', 'liqpay'),
('10000000-0000-0000-0000-000000000003', 'stripe'),
('10000000-0000-0000-0000-000000000004', 'stripe'),
('10000000-0000-0000-0000-000000000004', 'liqpay');

-- Secret API keys. As for real keys, the database gets only the SHA-256 and the first 12 characters. The demo casino
-- app (casino/) has the first key as its default, so a checkout works without setting anything up.
INSERT INTO merchant_api_keys (id, merchant_id, key_hash, key_prefix, created_at)
SELECT gen_random_uuid(), k.merchant_id::uuid, encode(sha256(k.api_key::bytea), 'hex'), left(k.api_key, 12),
       now() - interval '14 days'
FROM (VALUES
    ('10000000-0000-0000-0000-000000000001', 'jpay_sk_demoShopKey_2026_onlyForLocalDemos'),
    ('10000000-0000-0000-0000-000000000002', 'jpay_sk_bookShopKey_2026_onlyForLocalDemos'),
    ('10000000-0000-0000-0000-000000000003', 'jpay_sk_tripShopKey_2026_onlyForLocalDemos')
) AS k (merchant_id, api_key);

-- ---------- Payments, newest first ----------
INSERT INTO payments (id, version, status, amount, currency, merchant_reference, merchant_id, provider_id, created_at)
SELECT p.id::uuid, 0, p.status, p.amount, p.currency, p.reference, p.merchant_id::uuid, p.provider_id,
       now() - p.age::interval
FROM (VALUES
    -- 01 The buyer has the link and hasn't paid yet.
    ('20000001-0000-4000-8000-000000000000', 'INITIATED', 20.00, 'USD', 'chips-7301', '10000000-0000-0000-0000-000000000001', 'stripe', '2 minutes'),
    -- 02 Created through the API; Stripe has it and hasn't answered yet, which is still normal.
    ('20000002-0000-4000-8000-000000000000', 'PROCESSING', 320.00, 'EUR', 'trip-2207', '10000000-0000-0000-0000-000000000003', 'stripe', '5 minutes'),
    -- 03 The bank declined the card; the payment waits for another one.
    ('20000003-0000-4000-8000-000000000000', 'INITIATED', 60.00, 'USD', 'chips-7288', '10000000-0000-0000-0000-000000000001', 'stripe', '9 minutes'),
    -- 04 Stripe was down, and nobody else takes EUR, so there was nothing to fall back on.
    ('20000004-0000-4000-8000-000000000000', 'INITIATED', 18.00, 'EUR', 'chips-7264', '10000000-0000-0000-0000-000000000001', 'stripe', '15 minutes'),
    -- 05 Stuck: the buyer paid, LiqPay never reported the result. The operator resolves it by hand.
    ('20000005-0000-4000-8000-000000000000', 'PROCESSING', 800.00, 'UAH', 'chips-7190', '10000000-0000-0000-0000-000000000001', 'liqpay', '2 hours 14 minutes'),
    -- 06 The simplest case: the first provider charged the card.
    ('20000006-0000-4000-8000-000000000000', 'SUCCEEDED', 20.00, 'USD', 'chips-7152', '10000000-0000-0000-0000-000000000001', 'stripe', '3 hours'),
    -- 07 Failover: Stripe didn't answer, LiqPay took the same card.
    ('20000007-0000-4000-8000-000000000000', 'SUCCEEDED', 5.00, 'USD', 'chips-7077', '10000000-0000-0000-0000-000000000001', 'liqpay', '5 hours'),
    -- 08 Two cards: not enough money on the first, the second went through.
    ('20000008-0000-4000-8000-000000000000', 'SUCCEEDED', 590.00, 'UAH', 'order-1307', '10000000-0000-0000-0000-000000000002', 'liqpay', '1 day 2 hours'),
    -- 09 Stuck for longer, created through the API.
    ('20000009-0000-4000-8000-000000000000', 'PROCESSING', 1240.00, 'EUR', 'trip-2184', '10000000-0000-0000-0000-000000000003', 'stripe', '1 day 3 hours'),
    -- 10 Refunded by an administrator.
    ('20000010-0000-4000-8000-000000000000', 'REFUNDED', 60.00, 'USD', 'chips-6940', '10000000-0000-0000-0000-000000000001', 'stripe', '1 day 6 hours'),
    -- 11 Was stuck; an operator asked Stripe and marked it as paid.
    ('20000011-0000-4000-8000-000000000000', 'SUCCEEDED', 480.00, 'EUR', 'trip-2171', '10000000-0000-0000-0000-000000000003', 'stripe', '2 days'),
    -- 12 The provider took the payment and later reported that it failed. Failed is final.
    ('20000012-0000-4000-8000-000000000000', 'FAILED', 1450.00, 'UAH', 'order-1291', '10000000-0000-0000-0000-000000000002', 'liqpay', '2 days 5 hours'),
    -- 13 The buyer never paid and the link expired.
    ('20000013-0000-4000-8000-000000000000', 'INITIATED', 5.00, 'EUR', 'chips-6615', '10000000-0000-0000-0000-000000000001', 'stripe', '3 days'),
    -- 14 A merchant with one provider.
    ('20000014-0000-4000-8000-000000000000', 'SUCCEEDED', 320.00, 'UAH', 'order-1284', '10000000-0000-0000-0000-000000000002', 'liqpay', '3 days 4 hours'),
    -- 15 Routing by currency: Stripe comes first but doesn't take UAH, so LiqPay got it.
    ('20000015-0000-4000-8000-000000000000', 'SUCCEEDED', 2400.00, 'UAH', 'chips-6402', '10000000-0000-0000-0000-000000000001', 'liqpay', '4 days'),
    -- 16 A large payment in EUR.
    ('20000016-0000-4000-8000-000000000000', 'SUCCEEDED', 2150.00, 'EUR', 'trip-2140', '10000000-0000-0000-0000-000000000003', 'stripe', '5 days')
) AS p (id, status, amount, currency, reference, merchant_id, provider_id, age);

-- Every time JPay sent a payment to a provider, with the provider's answer. From the card only the brand and the last
-- four digits are kept. Payments created through the API have no card.
INSERT INTO payment_attempts (id, payment_id, provider_id, attempt_number, result, created_at, card_label, detail)
SELECT gen_random_uuid(), p.id, a.provider_id, a.number, a.result, p.created_at + a.after::interval, a.card, a.detail
FROM (VALUES
    ('trip-2207', 1, 'stripe', 'SUBMITTED', '0 seconds', NULL, NULL),
    ('chips-7288', 1, 'stripe', 'FAILED', '70 seconds', 'Visa •••• 0002', 'Your card was declined.'),
    ('chips-7264', 1, 'stripe', 'FAILED', '95 seconds', 'Visa •••• 0119', 'Stripe is unavailable'),
    ('chips-7190', 1, 'liqpay', 'SUBMITTED', '80 seconds', 'Visa •••• 4242', NULL),
    ('chips-7152', 1, 'stripe', 'SUCCEEDED', '55 seconds', 'Visa •••• 4242', NULL),
    ('chips-7077', 1, 'stripe', 'FAILED', '65 seconds', 'Visa •••• 0119', 'Stripe is unavailable'),
    ('chips-7077', 2, 'liqpay', 'SUCCEEDED', '65 seconds', 'Visa •••• 0119', NULL),
    ('order-1307', 1, 'liqpay', 'FAILED', '90 seconds', 'Visa •••• 9995', 'Your card doesn''t have enough money.'),
    ('order-1307', 2, 'liqpay', 'SUCCEEDED', '150 seconds', 'Mastercard •••• 4444', NULL),
    ('trip-2184', 1, 'stripe', 'SUBMITTED', '0 seconds', NULL, NULL),
    ('chips-6940', 1, 'stripe', 'SUCCEEDED', '45 seconds', 'Mastercard •••• 4444', NULL),
    ('trip-2171', 1, 'stripe', 'SUCCEEDED', '0 seconds', NULL, 'Resolved by operator: Stripe ticket 4411, paid on their side'),
    ('order-1291', 1, 'liqpay', 'FAILED', '0 seconds', NULL, NULL),
    ('order-1284', 1, 'liqpay', 'SUCCEEDED', '50 seconds', 'Visa •••• 4242', NULL),
    ('chips-6402', 1, 'liqpay', 'SUCCEEDED', '75 seconds', 'Visa •••• 4242', NULL),
    ('trip-2140', 1, 'stripe', 'SUCCEEDED', '130 seconds', 'Mastercard •••• 4444', NULL)
) AS a (reference, number, provider_id, result, after, card, detail)
JOIN payments p ON p.merchant_reference = a.reference;

-- Checkout pages, at /pay/{token}. Real tokens are random; these are readable so the pages are easy to open in a demo.
-- A link works for one hour. paid_after is when a provider took the card, counted from the opening of the checkout.
INSERT INTO checkout_sessions (id, version, payment_id, token, description, return_url, customer_email, cardholder_name,
                               card_brand, card_last4, card_exp_month, card_exp_year, last_error, card_declined,
                               created_at, expires_at, completed_at)
SELECT gen_random_uuid(), 0, p.id, c.token, c.description,
       CASE p.merchant_id WHEN '10000000-0000-0000-0000-000000000001' THEN 'http://localhost:8082/return'
                          WHEN '10000000-0000-0000-0000-000000000002' THEN 'https://sovabooks.example/thanks'
                          ELSE 'https://nordlys.example/booking' END,
       c.email, c.holder, c.brand, c.last4, c.exp_month, c.exp_year, c.last_error, c.card_declined,
       p.created_at, p.created_at + interval '1 hour', p.created_at + c.paid_after::interval
FROM (VALUES
    ('chips-7301', 'cs_demo_open', '500 chips (Stack)', NULL, NULL, NULL, NULL, NULL, NULL, NULL, FALSE, NULL),
    ('chips-7288', 'cs_demo_declined', '2 000 chips (High roller)', 'dmytro@example.com', 'Dmytro Bondar', 'Visa', '0002', 4, 2030, 'Your card was declined.', TRUE, NULL),
    ('chips-7264', 'cs_demo_stripe_down', '500 chips (Stack)', 'sofia@example.com', 'Sofia Lysenko', 'Visa', '0119', 9, 2029, 'We couldn''t reach the payment network. Please try again in a few minutes.', FALSE, NULL),
    ('chips-7190', 'cs_demo_stuck', '500 chips (Stack)', 'andrii@example.com', 'Andrii Tkachuk', 'Visa', '4242', 11, 2029, NULL, FALSE, '80 seconds'),
    ('chips-7152', 'cs_demo_paid', '500 chips (Stack)', 'olena@example.com', 'Olena Kovalenko', 'Visa', '4242', 12, 2028, NULL, FALSE, '55 seconds'),
    ('chips-7077', 'cs_demo_failover', '100 chips (Handful)', 'marko@example.com', 'Marko Savchuk', 'Visa', '0119', 6, 2029, NULL, FALSE, '65 seconds'),
    ('order-1307', 'cs_demo_second_card', 'Kobzar, illustrated edition', 'taras@example.com', 'Taras Melnyk', 'Mastercard', '4444', 3, 2029, NULL, FALSE, '150 seconds'),
    ('chips-6940', 'cs_demo_refunded', '2 000 chips (High roller)', 'yulia@example.com', 'Yulia Marchenko', 'Mastercard', '4444', 8, 2028, NULL, FALSE, '45 seconds'),
    ('chips-6615', 'cs_demo_expired', '100 chips (Handful)', NULL, NULL, NULL, NULL, NULL, NULL, NULL, FALSE, NULL),
    ('order-1284', 'cs_demo_books', 'Two paperbacks', 'nadia@example.com', 'Nadia Hrytsenko', 'Visa', '4242', 1, 2030, NULL, FALSE, '50 seconds'),
    ('chips-6402', 'cs_demo_hryvnia', '2 000 chips (High roller)', 'olena@example.com', 'Olena Kovalenko', 'Visa', '4242', 12, 2028, NULL, FALSE, '75 seconds'),
    ('trip-2140', 'cs_demo_trip', 'Lofoten, 5 nights for two', 'ihor@example.com', 'Ihor Polishchuk', 'Mastercard', '4444', 5, 2030, NULL, FALSE, '130 seconds')
) AS c (reference, token, description, email, holder, brand, last4, exp_month, exp_year, last_error, card_declined, paid_after)
JOIN payments p ON p.merchant_reference = c.reference;

-- ---------- Documents ----------
-- Examples of what the Documents page shows. No model read them: the file names say "example", and the document's page
-- says "Read by: demo example".
-- The first three belong to payments 05, 08 and 09, so the numbers can be compared with the payment.
INSERT INTO image_analyses (id, file_name, content_type, size_bytes, status, result, model, error_message,
                            processing_time_ms, created_at, uploaded_by)
SELECT d.id::uuid, d.file_name, d.content_type, d.size_bytes, 'ANALYZED',
       jsonb_build_object('documentType', d.type, 'merchantName', d.merchant, 'totalAmount', d.total,
                          'currency', d.currency,
                          'transactionDate', to_char(p.created_at + d.paid_after::interval, 'YYYY-MM-DD"T"HH24:MI'),
                          'paymentMethod', d.method, 'summary', d.summary, 'confidence', d.confidence),
       'demo example', NULL, d.took_ms, now() - d.age::interval, 'operator'
FROM (VALUES
    -- The buyer of the stuck payment 05 sent this: the bank did take the money.
    ('70000001-0000-4000-8000-000000000000', 'chips-7190', 'example-bank-app.png', 'image/png', 412300, 'PAYMENT_CONFIRMATION', 'Deep Stack Casino', 800.00, 'UAH', '80 seconds', 'Visa card ending 4242', 'The bank app shows 800.00 UAH paid to Deep Stack Casino by card. The payment is marked as completed.', 0.96, 4200, '40 minutes'),
    ('70000002-0000-4000-8000-000000000000', 'order-1307', 'example-receipt.jpg', 'image/jpeg', 1843200, 'RECEIPT', 'Sova Books', 590.00, 'UAH', '150 seconds', 'Mastercard card ending 4444', 'Receipt from Sova Books for one book, paid by card in full.', 0.91, 5100, '22 hours'),
    -- An invoice asks for money: it has no payment date and no card.
    ('70000003-0000-4000-8000-000000000000', 'trip-2184', 'example-invoice.webp', 'image/webp', 268400, 'INVOICE', 'Nordlys Travel', 1240.00, 'EUR', NULL, NULL, 'Invoice from Nordlys Travel for 1240.00 EUR. The corner with the date is cut off, and nothing shows that it was paid.', 0.64, 4700, '1 day 1 hour'),
    ('70000004-0000-4000-8000-000000000000', NULL, 'example-cat.jpg', 'image/jpeg', 2306900, 'OTHER', NULL, NULL, NULL, NULL, NULL, 'A photo of a cat on a sofa. There is no payment information in it.', 0.98, 3600, '2 days 3 hours')
) AS d (id, reference, file_name, content_type, size_bytes, type, merchant, total, currency, paid_after, method, summary, confidence, took_ms, age)
LEFT JOIN payments p ON p.merchant_reference = d.reference;

-- What an upload looks like when the model can't be used: it is kept, and a person reads the document.
INSERT INTO image_analyses (id, file_name, content_type, size_bytes, status, result, model, error_message,
                            processing_time_ms, created_at, uploaded_by) VALUES
('70000005-0000-4000-8000-000000000000', 'example-not-read.jpg', 'image/jpeg', 987600, 'FALLBACK',
 '{"documentType": "UNKNOWN", "merchantName": null, "totalAmount": null, "currency": null, "transactionDate": null, "paymentMethod": null, "summary": "Automatic analysis is unavailable for this file; review the document manually.", "confidence": 0.0}',
 'demo example', 'IllegalStateException: No model is configured: set ANTHROPIC_API_KEY to enable AI analysis',
 0, now() - interval '3 days', 'operator');

-- ---------- Staff ----------
-- The administrator (admin / admin123) comes from jpay.security.bootstrap-admin.password in application-demo.properties.
INSERT INTO users (id, username, password, role, enabled, password_change_required) VALUES
-- operator / operator123
('40000000-0000-0000-0000-000000000001', 'operator', '$2y$10$XPFw0LvFdEu16LQodzPTHuSk00D67XwakhVOAEPDTlj4MrcnQpqGq', 'ROLE_OPERATOR', TRUE, FALSE),
-- iryna / Welcome2JPay2026: a temporary password, has to be replaced at the first login.
('40000000-0000-0000-0000-000000000002', 'iryna', '$2y$10$P8hGTotGR0gTkZheCuD.ZuAhoGangU7oSZD2NdceISP62gNqm0.Zu', 'ROLE_OPERATOR', TRUE, TRUE),
-- maksym / operator123: switched off, so even the right password doesn't work.
('40000000-0000-0000-0000-000000000003', 'maksym', '$2y$10$XPFw0LvFdEu16LQodzPTHuSk00D67XwakhVOAEPDTlj4MrcnQpqGq', 'ROLE_OPERATOR', FALSE, FALSE);
