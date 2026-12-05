INSERT INTO merchants (id, name, contact_email, default_currency) VALUES
('10000000-0000-0000-0000-000000000001', 'Vyshnia Casino', 'cashier@vyshnia.example', 'USD'),
('10000000-0000-0000-0000-000000000002', 'Demo Books', 'books@example.com', 'UAH');

INSERT INTO merchant_providers (merchant_id, provider_id) VALUES
('10000000-0000-0000-0000-000000000001', 'stripe'),
('10000000-0000-0000-0000-000000000001', 'liqpay'),
('10000000-0000-0000-0000-000000000002', 'liqpay');

INSERT INTO payments (id, version, status, amount, currency, merchant_reference, merchant_id, provider_id, created_at) VALUES
('20000000-0000-0000-0000-000000000001', 0, 'PROCESSING', 19.99, 'USD', 'demo-order-1', '10000000-0000-0000-0000-000000000001', 'stripe', '2026-01-01T10:00:00Z'),
('20000000-0000-0000-0000-000000000002', 0, 'SUCCEEDED', 250.00, 'UAH', 'demo-order-2', '10000000-0000-0000-0000-000000000002', 'liqpay', '2026-01-01T11:00:00Z'),
('20000000-0000-0000-0000-000000000003', 0, 'PROCESSING', 5.00, 'EUR', 'demo-without-attempts', NULL, 'stripe', '2026-01-01T12:00:00Z'),
('20000000-0000-0000-0000-000000000004', 0, 'SUCCEEDED', 20.00, 'USD', 'chips-4821', '10000000-0000-0000-0000-000000000001', 'liqpay', '2026-01-02T09:15:00Z'),
('20000000-0000-0000-0000-000000000005', 0, 'SUCCEEDED', 590.00, 'UAH', 'order-1307', '10000000-0000-0000-0000-000000000002', 'liqpay', '2026-01-02T10:40:00Z'),
('20000000-0000-0000-0000-000000000006', 0, 'INITIATED', 5.00, 'EUR', 'chips-5560', '10000000-0000-0000-0000-000000000001', 'stripe', '2026-01-02T11:05:00Z');

INSERT INTO payment_attempts (id, payment_id, provider_id, attempt_number, result, created_at) VALUES
('30000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001', 'liqpay', 1, 'FAILED', '2026-01-01T10:00:01Z'),
('30000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000001', 'stripe', 2, 'SUBMITTED', '2026-01-01T10:00:02Z'),
('30000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000002', 'liqpay', 1, 'SUCCEEDED', '2026-01-01T11:00:01Z');

-- Payments made on the hosted checkout page: each try records the card's brand and last four digits, never more.
INSERT INTO payment_attempts (id, payment_id, provider_id, attempt_number, result, created_at, card_label, detail) VALUES
('30000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000004', 'stripe', 1, 'FAILED', '2026-01-02T09:16:10Z', 'Visa •••• 0119', 'Stripe is unavailable'),
('30000000-0000-0000-0000-000000000005', '20000000-0000-0000-0000-000000000004', 'liqpay', 2, 'SUCCEEDED', '2026-01-02T09:16:10Z', 'Visa •••• 0119', NULL),
('30000000-0000-0000-0000-000000000006', '20000000-0000-0000-0000-000000000005', 'liqpay', 1, 'FAILED', '2026-01-02T10:41:30Z', 'Visa •••• 0002', 'Your card was declined.'),
('30000000-0000-0000-0000-000000000007', '20000000-0000-0000-0000-000000000005', 'liqpay', 2, 'SUCCEEDED', '2026-01-02T10:42:05Z', 'Mastercard •••• 4444', NULL);

INSERT INTO checkout_sessions (id, version, payment_id, token, description, return_url, customer_email, cardholder_name,
                               card_brand, card_last4, card_exp_month, card_exp_year, last_error, created_at, expires_at, completed_at) VALUES
('50000000-0000-0000-0000-000000000004', 0, '20000000-0000-0000-0000-000000000004', 'cs_demo_paid_after_failover_0000000004',
 '500 chips (Stack)', 'http://localhost:8080/shop/return', 'olena@example.com', 'Olena Kovalenko',
 'Visa', '0119', 12, 2028, NULL, '2026-01-02T09:15:00Z', '2026-01-02T10:15:00Z', '2026-01-02T09:16:10Z'),
('50000000-0000-0000-0000-000000000005', 0, '20000000-0000-0000-0000-000000000005', 'cs_demo_paid_second_card_000000000005',
 'Kobzar, illustrated edition', 'http://localhost:8080/shop/return', 'taras@example.com', 'Taras Melnyk',
 'Mastercard', '4444', 3, 2029, NULL, '2026-01-02T10:40:00Z', '2026-01-02T11:40:00Z', '2026-01-02T10:42:05Z'),
('50000000-0000-0000-0000-000000000006', 0, '20000000-0000-0000-0000-000000000006', 'cs_demo_expired_unpaid_000000000006',
 '100 chips (Handful)', 'http://localhost:8080/shop/return', NULL, NULL,
 NULL, NULL, NULL, NULL, NULL, '2026-01-02T11:05:00Z', '2026-01-02T12:05:00Z', NULL);

-- Vyshnia Casino's secret API key (only its SHA-256 is stored, as for real keys). The demo casino at /shop uses the key
-- itself, jpay_sk_demoShopKey_2026_onlyForLocalDemos, so a checkout works without setting anything up.
INSERT INTO merchant_api_keys (id, merchant_id, key_hash, key_prefix, created_at) VALUES
('60000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001',
 '94c57305d0d644ec4fe333a175e2a07ac4e65b3ce6df32f9266a681c53dc8a91', 'jpay_sk_demo', '2026-01-01T09:00:00Z');

INSERT INTO demo_shop_settings (id, api_key, updated_at) VALUES
(1, 'jpay_sk_demoShopKey_2026_onlyForLocalDemos', '2026-01-01T09:00:00Z');

-- Demo staff accounts (BCrypt hashes of operator123 and viewer123). The administrator comes from
-- jpay.security.bootstrap-admin.password in application-demo.properties.
INSERT INTO users (id, username, password, role, enabled, password_change_required) VALUES
('40000000-0000-0000-0000-000000000001', 'operator', '$2y$10$XPFw0LvFdEu16LQodzPTHuSk00D67XwakhVOAEPDTlj4MrcnQpqGq', 'ROLE_OPERATOR', TRUE, FALSE),
('40000000-0000-0000-0000-000000000002', 'viewer', '$2y$10$XQ3ObVxg67zCnaOpsyWjG.JjxN9b/acmRmO1o01Et3sOYda4rX062', 'ROLE_VIEWER', TRUE, FALSE);
