# JPay Admin Panel Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A separate admin panel under `/admin` (Overview, Payments with corrections, Merchants, Providers, Users, Audit log) in the Ink-rail shell, while the operator UI loses every admin action.

**Architecture:** Each Modulith module owns its admin pages (`payments.web.admin`, `security`, `audit.web`); a new `admin` module owns only the Overview, which combines `payments`, `scheduling` and `audit` through their public APIs. Shared payment-log logic moves into `PaymentLog`, shared markup into `payments/parts.html` fragments. One CSS file.

**Tech Stack:** Java 25, Spring Boot (MVC, Security, Data JPA), Thymeleaf + extras-springsecurity6, Spring Modulith, PostgreSQL via Testcontainers, Playwright.

**Spec:** `docs/superpowers/specs/2026-12-10-admin-panel-design.md` (read it first; DESIGN.md is the visual source of truth).

## Global Constraints

- Build/test: `JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home ./mvnw -B verify` (Docker must be running). Single IT: `./mvnw -B verify -Dit.test=AdminAccessIT -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false`. Single unit test: `./mvnw -B test -Dtest=RouteMapTest`.
- Baseline before work: 197 unit + 123 IT tests, all green.
- UI copy in English, sentence case, no ALL CAPS except status pills; DESIGN.md tokens only, no inline styles, no hex in templates.
- `/admin` and `/admin/**` → `hasRole('ADMIN')` in `SecurityConfig` web chain **and** class-level `@PreAuthorize("hasRole('ADMIN')")` on every admin controller.
- Domain rules unchanged: settled payment (SUCCEEDED/FAILED/REFUNDED) is read-only; only FAILED payments can be deleted; merchant/provider in use can't be deleted.
- Every admin POST redirects (PRG) with a flash `message` (success) or `error`; service exceptions never surface as 500.
- Stuck threshold: `${jpay.scheduling.stale-monitor.threshold:PT30M}` everywhere.
- `ModularityTest` stays green; no new module dependency cycles.
- Commits: no `Co-Authored-By` trailer (user memory). Message style: short imperative sentence, like the existing history ("Add …", "Move …").

## Review Focus

1. **Operator replays an admin form POST** (copied from devtools) → must get 403, never a redirect with a success flash. Pinned in Task 2 (`AdminAccessIT.operatorIsForbiddenEverywhere`) over every admin POST route.
2. **Two tabs: admin edits a payment that settled meanwhile** (reference/attempt form submitted after a webhook made it SUCCEEDED) → flash "This payment has ended, so its history can't be changed. Nothing was changed.", data untouched. Pinned in Task 7.
3. **Merchant with payments** → no Delete button, and a forced POST gets the flash "… has payments, so it can't be deleted…", merchant still there. Pinned in Task 4.
4. **Empty system** (no snapshots, no shedlock rows, no audit rows, no merchants) → Overview renders with "Not checked yet" / "Not run yet" and no 500. Pinned in Task 10 (`AdminOverviewIT.rendersOnAnEmptySystem` uses a fresh merchant-less view by asserting texts that exist only in empty states where possible; at minimum unit-level `RouteMapTest.noMerchants`).
5. **Audit filter values from the URL that don't exist** (`?action=NOPE&user=ghost&page=-3`) → empty result + "No records match", page clamped to 0. Pinned in Task 9.

---

## File Structure

| File | Responsibility |
|---|---|
| `payments/domain/Payment.java` (modify) | `stuckFor(Instant, Duration)` |
| `payments/service/ProviderCatalog.java` (moved from `web/page`, now public) | provider names, order, currencies |
| `payments/service/PaymentService(.Impl)` + `repository/JpaPaymentRepository` (modify) | `countStuck(Duration)` |
| `payments/web/page/PaymentLog.java` (new) | list/detail view data shared by operator and admin; `TrackStep`, `RouteStep` |
| `payments/web/page/PaymentPageController.java` (modify) | operator log: list, detail, resolve (no refund) |
| `payments/web/page/MerchantPageController.java` (modify) | operator merchants: list only |
| `payments/web/admin/AdminPaymentPageController.java` (new) | admin payments + corrections |
| `payments/web/admin/AdminPaymentForm.java` (new) | new-payment form bean |
| `payments/web/admin/AdminMerchantPageController.java` (new) | admin merchants |
| `payments/web/admin/AdminProviderPageController.java`, `ProviderForm.java` (new) | admin providers |
| `security/SecurityConfig.java`, `security/RoleBasedLoginSuccessHandler.java` (new), `HomePageController` | access + landing |
| `security/UserPageController.java` (modify) | `/admin/users` |
| `scheduling/SchedulingStatus.java` + records (new) | job runs, health, summary, retry queue |
| `audit/AuditTrail.java`, `AuditEntry`, `AuditFilter`, `AuditActionLabels` (new), `AuditLogRepository` (modify) | reading the audit log |
| `audit/web/AuditPageController.java` (new) | `/admin/audit` |
| `admin/package-info.java`, `AdminOverviewController`, `AdminNav`, `RouteMap` (new) | Overview + rail counter |
| `templates/fragments/admin.html` (new) | admin head, rail, flash |
| `templates/payments/parts.html` (new) | shared payment fragments |
| `templates/admin/**` (new), `templates/users/*` (moved) | admin pages |
| `static/css/app.css` (modify) | `/* ---------- Admin panel ---------- */` section |
| `DESIGN.md`, `docs/*.md` | docs |

---

### Task 1: Shared payment groundwork

**Files:**
- Modify: `src/main/java/ukma/jpay/payments/domain/Payment.java`, `payments/service/PaymentService.java`, `payments/service/PaymentServiceImpl.java`, `payments/repository/JpaPaymentRepository.java`, `payments/web/page/PaymentPageController.java`, `MerchantPageController.java`
- Move: `payments/web/page/ProviderCatalog.java` → `payments/service/ProviderCatalog.java` (public class, public methods)
- Create: `payments/web/page/PaymentLog.java`
- Test: `src/test/java/ukma/jpay/payments/domain/PaymentStuckTest.java`, modify `payments/web/page/PaymentPageHelpersTest.java`

**Interfaces:**
- Produces:
  - `Optional<Duration> Payment.stuckFor(Instant now, Duration threshold)`: present only when `status == PROCESSING` and `now - createdAt > threshold`.
  - `long PaymentService.countStuck(Duration threshold)`: count of PROCESSING payments with `createdAt < now - threshold` (repo: `long countByStatusAndCreatedAtBefore(TransactionStatus status, Instant cutoff)`).
  - `public class ProviderCatalog` in `ukma.jpay.payments.service` with the same methods as today, now `public`.
  - `@Component public class PaymentLog` in `payments.web.page`:
    - `void fillList(Model model, String status, UUID merchantId, String base)`: exactly today's list attributes plus `base` (`"/payments"` or `"/admin/payments"`).
    - `PaymentDetails fillDetail(Model model, UUID paymentId, String base)`: today's detail attributes plus `base`; throws `ResponseStatusException(NOT_FOUND)`.
    - `static List<TrackStep> track(TransactionStatus)`, `public record TrackStep(String label, String state)`, `public record RouteStep(String id, String name, String state, List<String> currencies)`.

- [ ] **Step 1: Write `PaymentStuckTest`**: `processingOlderThanThresholdIsStuck` (createdAt = now−31 min, threshold 30 min → `Optional.of(31 min)`), `processingWithinThresholdIsNot`, `otherStatusesAreNeverStuck` (INITIATED/SUCCEEDED created 2 h ago → empty).
- [ ] **Step 2: Run** `./mvnw -B test -Dtest=PaymentStuckTest` → FAIL (method missing).
- [ ] **Step 3: Implement** `stuckFor`, `countStuck`, move `ProviderCatalog`, extract `PaymentLog` (move list/detail/route/track/stuck code out of `PaymentPageController`, which now delegates and passes `base="/payments"`). Point `PaymentPageHelpersTest` at `PaymentLog.track`.
- [ ] **Step 4: Run** `./mvnw -B verify` → all 197+3 unit and 123 IT green (behaviour unchanged).
- [ ] **Step 5: Commit** `Extract the payment log for reuse by the admin panel`.

### Task 2: Admin shell, access rules and landing

**Files:**
- Create: `admin/package-info.java` (`@org.springframework.modulith.ApplicationModule(displayName = "Admin panel")`), `admin/AdminNav.java`, `admin/AdminOverviewController.java` (temporary: renders `admin/overview` with only the heading), `security/RoleBasedLoginSuccessHandler.java`, `templates/fragments/admin.html`, `templates/admin/overview.html`
- Modify: `SecurityConfig.java`, `payments/web/page/HomePageController.java`, `templates/fragments/layout.html`, `templates/error/403.html`, `static/css/app.css`
- Test: `src/test/java/ukma/jpay/integration/AdminAccessIT.java`, modify `RoleAccessIT.webPagesFollowTheSameRoles`

**Interfaces:**
- Produces:
  - `@Component("adminNav") class AdminNav { public long stuckCount() }` (uses `PaymentService.countStuck`).
  - Fragments in `fragments/admin.html`: `head(title)` (title `title + ' · JPay admin'`, same favicon/fonts/app.css as `layout :: head`), `rail(active)` where `active ∈ {overview, payments, audit, merchants, providers, users}`, `flash` (renders `message` as `.alert-success`, `error` as `.alert-error`).
  - Page skeleton every admin template uses:
    ```html
    <body class="admin"><div class="admin-shell">
      <aside th:replace="~{fragments/admin :: rail('payments')}"></aside>
      <main class="admin-main stack">…</main>
    </div></body>
    ```
  - Rail markup: `nav[aria-label="Admin"]`; items are links with `aria-current="page"` on the active one; Payments shows `.rail-count` with `@adminNav.stuckCount()` when > 0 (`aria-label="N need attention"`); footer: avatar + `sec:authentication="name"` + "Administrator", links "Operator view" (`/payments`), "Change password" (`/password/change`), and a POST `/logout` form button "Log out".
- Copy:
  - Operator header: remove Users; for admins add `<a class="btn btn-secondary btn-sm" href="/admin">Admin panel</a>` before "Change password".
  - 403: title "This page is for administrators", text "Your account can't open the admin panel or change JPay's setup. Ask an administrator if you need that access.", button "Back to payments" → `/payments`.

- [ ] **Step 1: Write `AdminAccessIT`** (`@IntegrationTest`):
  - `adminLandsOnAdminPanel`: `formLogin("/login").user("admin").password("admin123")` → `redirectedUrl("/admin")`; operator → `/payments`.
  - `homeFollowsTheRole`: `GET /` as admin → `/admin`; as operator → `/payments`.
  - `operatorIsForbiddenEverywhere`: parameterized over GET `/admin`, `/admin/payments`, `/admin/payments/new`, `/admin/merchants`, `/admin/merchants/new`, `/admin/providers`, `/admin/users`, `/admin/audit` and POST (with csrf) `/admin/payments`, `/admin/payments/{id}/refund`, `/admin/payments/{id}/delete`, `/admin/payments/{id}/reference`, `/admin/payments/{id}/attempts`, `/admin/merchants`, `/admin/merchants/{id}/api-key`, `/admin/merchants/{id}/delete`, `/admin/providers/stripe`, `/admin/users` → 403 (random UUIDs are fine: security rejects before lookup).
  - `adminSeesTheShell`: `GET /admin` as admin → 200, body contains `class="admin-shell"`, `Operator view`, `aria-label="Admin"`.
  - `operatorHeaderHasNoAdminLinks`: `GET /payments` as operator → body lacks `href="/admin"` and `href="/users"`; as admin → contains `Admin panel`.
- [ ] **Step 2: Run** `-Dit.test=AdminAccessIT` → FAIL.
- [ ] **Step 3: Implement**. `SecurityConfig` web chain: add `.requestMatchers("/admin", "/admin/**").hasRole("ADMIN")` before `anyRequest`; replace `defaultSuccessUrl("/payments", true)` with `.successHandler(new RoleBasedLoginSuccessHandler())` (ROLE_ADMIN → `/admin`, else `/payments`, context-path aware). `HomePageController.home(Authentication)` redirects the same way. CSS: add the Admin panel section (shell grid `240px 1fr`, rail on `--ink`, active item `#184437` + 3 px `#8CA0FF` bar, count pill `#F6C27A`/Ink, `.admin-main` padding 32/36, `max-width: 1280px`; ≤ 960 px rail becomes a top bar with horizontally scrolling nav; dark theme: rail keeps Ink, `border-right: 1px solid var(--border)`). Rail tokens go in `:root` as `--rail-bg`, `--rail-text`, `--rail-muted`, `--rail-active-bg`, `--rail-accent`, `--rail-border`, `--rail-count-bg` (values from DESIGN.md §3.3).
- [ ] **Step 4: Update** `RoleAccessIT.webPagesFollowTheSameRoles` for the new routes (operator `GET /admin/merchants/new` → 403; admin `/admin/users` → 200; old `/users` for admin → 404).
- [ ] **Step 5: Run** `-Dit.test='AdminAccessIT,RoleAccessIT,UserManagementIT'` → AdminAccessIT, RoleAccessIT green (UserManagementIT login assertions for admin still expect `/payments` only for operators — fix any that log in as admin).
- [ ] **Step 6: Commit** `Add the admin panel shell and send admins to it after login`.

### Task 3: Users in the admin panel

**Files:**
- Modify: `security/UserPageController.java` (`@RequestMapping("/admin/users")`, redirects to `/admin/users`), `SecurityConfig` (drop `/users` rule)
- Move: `templates/users/list.html`, `users/form.html` → `templates/admin/users/` (admin shell, `rail('users')`)
- Test: modify `UserManagementIT` (all `/users…` → `/admin/users…`, `redirectedUrl("/admin/users")`)

- [ ] **Step 1: Update `UserManagementIT` URLs** → run → FAIL (404).
- [ ] **Step 2: Implement**: move mapping and templates; template copy unchanged; form "Cancel" → `/admin/users`.
- [ ] **Step 3: Run** `-Dit.test='UserManagementIT,AdminAccessIT,RoleAccessIT'` → green.
- [ ] **Step 4: Commit** `Move user management into the admin panel`.

### Task 4: Merchants in the admin panel

**Files:**
- Create: `payments/web/admin/AdminMerchantPageController.java`, `templates/admin/merchants/list.html`, `templates/admin/merchants/form.html`
- Modify: `MerchantPageController` (only `GET /merchants`), `templates/merchants/list.html` (read-only: no New merchant, no API key column, no key reveal; empty state text "Merchants appear here once an administrator adds them."), `MerchantForm` (+ `static MerchantForm from(Merchant)`), `SecurityConfig` (drop merchant rules)
- Delete: `templates/merchants/form.html`
- Test: `integration/AdminMerchantPagesIT.java`; modify `MerchantCrudIT` (POST → `/admin/merchants`), `e2e/ui/MerchantUiIT`, `e2e/ui/pages/*`

**Interfaces:**
- Consumes: `ProviderCatalog`, `MerchantService`, `MerchantApiKeyService`, `PaymentService.list()` (payment count per merchant).
- Model on list: `merchants`, `paymentCounts: Map<UUID, Long>`, `apiKeyPrefixes`, `providerNames`, `routedProviders`.
- Routes (all `@PreAuthorize("hasRole('ADMIN')")` at class level): `GET /admin/merchants`, `GET /new`, `POST /admin/merchants`, `GET /{id}/edit`, `POST /{id}`, `POST /{id}/api-key`, `POST /{id}/delete`.
- Copy: created → "Merchant \"X\" created" + key card (unchanged); updated → "Saved changes to X"; deleted → "Deleted X and its API key"; delete blocked (`ResourceInUseException`) → error "X has payments, so it can't be deleted. Payments keep a record of who they were for."; form title "New merchant" / "Edit X", submit "Create merchant" / "Save changes"; delete confirm "Delete X? Its API key stops working right away.".

- [ ] **Step 1: Write `AdminMerchantPagesIT`**: `adminEditsMerchant` (POST `/admin/merchants/{id}` with new name/email/currency/providers → redirect `/admin/merchants`, flash `Saved changes to …`, DB row changed), `editRejectsDuplicateEmail` (form re-rendered with error `is already used by another merchant`), `deletesMerchantWithoutPayments`, `refusesToDeleteMerchantWithPayments` (flash error contains "has payments", row still there), `listShowsDeleteOnlyWithoutPayments` (HTML contains delete form action only for the merchant with 0 payments), `newKeyIsShownOnce`, `operatorMerchantPageIsReadOnly` (`GET /merchants` as operator: no `New merchant`, no `api-key`).
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement** controller + templates (form shared by new/edit via `th:action` from model `formAction`, `editing` flag; reuse `merchant-form.js`). Table columns: Merchant · Currency · Providers · Payments (right-aligned) · API key · actions (`Edit` ghost link, `Delete` `btn-danger-outline btn-sm` with `data-confirm`, only when count is 0).
- [ ] **Step 4: Update Playwright**: `LoginPage.loginAs` waits for `/admin` for admin and `/payments` for operator, then opens `/admin/merchants` (admin) or `/merchants` (operator); `userCannotCreateMerchant` opens `/admin/merchants/new` and expects 403 heading; `invalidFormShowsValidationErrors` expects URL `/admin/merchants`.
- [ ] **Step 5: Run** `-Dit.test='AdminMerchantPagesIT,MerchantCrudIT,MerchantUiIT,RoleAccessIT,CorsIT'` → green.
- [ ] **Step 6: Commit** `Manage merchants from the admin panel`.

### Task 5: Providers in the admin panel

**Files:**
- Create: `payments/web/admin/AdminProviderPageController.java`, `ProviderForm.java` (`@NotBlank @Size(max=100) name`, `@NotNull @Min(1) @Max(999) Integer priority`), `templates/admin/providers/list.html`, `form.html`
- Test: `integration/AdminProviderPagesIT.java`

**Interfaces:**
- Consumes: `ProviderService`, `ProviderCatalog.currenciesOf`, `MerchantService.list()`, `PaymentService.list()`.
- Model: `providers` (routing order), `currencies: Map<String, List<String>>`, `merchantCounts`, `paymentCounts`, `connected: Set<String>` (ids with a client in code = non-empty currencies).
- Copy: page sentence "JPay tries each merchant's providers in this order and sends a payment to the first one that accepts its currency. Providers are built into JPay, so new ones are added in code, not here."; saved → "Saved X. JPay now tries it Nth."; delete only for not-connected providers, confirm "Delete X? No merchant or payment uses it."; in-use → error "X is still used by merchants or payments, so it can't be deleted.".

- [ ] **Step 1: Write `AdminProviderPagesIT`**: `adminRenamesAndReordersProvider` (POST `/admin/providers/liqpay` name "LiqPay UA", priority 0 → validation error; priority 5 → saved, DB updated; restore afterwards), `listIsInRoutingOrder` (Stripe row before LiqPay), `connectedProvidersCannotBeDeleted` (no delete form for stripe; forced POST → error flash, row still there), `orphanProviderCanBeDeleted` (create `orphan` via `ProviderService.create`, delete via page → gone).
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** → green.
- [ ] **Step 5: Commit** `Edit providers from the admin panel`.

### Task 6: Admin payments — log and card

**Files:**
- Create: `templates/payments/parts.html`, `payments/web/admin/AdminPaymentPageController.java`, `templates/admin/payments/list.html`, `detail.html`
- Modify: `templates/payments/list.html`, `detail.html` (use parts; remove refund panel), `PaymentPageController` (remove `refund`), `SecurityConfig` (drop refund rule)
- Test: `integration/AdminPaymentPagesIT.java` (first part); modify `CheckoutFlowIT` and `RoleAccessIT` refund URLs → `/admin/payments/{id}/refund`, `redirectedUrl("/admin/payments/" + id)`

**Interfaces:**
- Consumes: `PaymentLog.fillList/fillDetail(…, "/admin/payments")`, `PaymentService.resolve/refund`.
- Fragments in `payments/parts.html` (all read `${base}`): `summary`, `filters`, `table`, `filteredEmpty`, `hero`, `statusTrack` (track + next-step sentence), `resolvePanel(action)`, `refundPanel(action)`, `buyer`, `route`, `attempts`.
- Routes: `GET /admin/payments`, `GET /{id}`, `POST /{id}/resolve`, `POST /{id}/refund` — same messages as the operator versions; redirects to `/admin/payments/{id}`.
- Admin list has a primary button "New payment" (`/admin/payments/new`); back link on the card "Payments" → `/admin/payments`.

- [ ] **Step 1: Write tests**: `adminLogLinksToAdminCards` (`GET /admin/payments` contains `href="/admin/payments/<id>"`, filter links start with `/admin/payments`), `adminRefundsFromAdminCard`, `operatorCardHasNoRefund` (`GET /payments/{succeededId}` as operator and as admin → no `refund` action), `adminResolvesStuckPayment`.
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement** (operator pages must render identically apart from the removed refund panel). **Step 4: Run** `-Dit.test='AdminPaymentPagesIT,StuckPaymentIT,CheckoutFlowIT,RoleAccessIT,DocumentPageIT'` → green.
- [ ] **Step 5: Commit** `Show the payment log in the admin panel and move refunds there`.

### Task 7: Admin payments — corrections

**Files:**
- Create: `payments/web/admin/AdminPaymentForm.java` (`@NotNull UUID merchantId`, `@NotNull @DecimalMin("0.01") @Digits(integer=12, fraction=2) BigDecimal amount`, `@NotBlank @Pattern("^[A-Z]{3}$") String currency`, `@Size(max=64) String merchantReference`), `templates/admin/payments/new.html`
- Modify: `AdminPaymentPageController`, `templates/admin/payments/detail.html`
- Test: `AdminPaymentPagesIT` (second part)

**Interfaces:**
- Consumes: `PaymentService.create/updateReference/delete`, `PaymentAttemptService.create/updateResult/delete`, `ProviderCatalog.currencyOptions()`.
- Routes: `GET /new`, `POST /admin/payments`, `POST /{id}/reference` (param `merchantReference`), `POST /{id}/attempts` (params `providerId`, `result`), `POST /{id}/attempts/{attemptId}` (param `result`), `POST /{id}/attempts/{attemptId}/delete`, `POST /{id}/delete`.
- Error mapping → flash `error`: `PaymentSettledException` → "This payment has ended, so its history can't be changed. Nothing was changed."; `PaymentNotDeletableException` → "Only a failed payment can be deleted. Nothing was changed."; `ProviderNotFoundException` → "There's no provider with that id. Nothing was changed."; `AttemptNotFoundException`/`PaymentNotFoundException` → 404; on create, `UnsupportedCurrencyException` → field error on `currency`: "None of this merchant's providers accepts X.", `MerchantNotFoundException` → field error on `merchantId`.
- Success copy: created → "Payment created and sent to {provider}. It stays processing until {provider} answers."; reference → "Order number saved."; attempt added → "Attempt #N added."; attempt changed → "Attempt #N is now {result}."; attempt deleted → "Attempt #N deleted."; payment deleted → "Deleted the failed payment of {amount} {currency}." (redirect `/admin/payments`).
- Card "Corrections" section (`aria-labelledby="corrections-title"`): open → inline reference form; FAILED → delete panel (`btn-danger-outline`, confirm "Delete this failed payment and its attempts? This can't be undone."); SUCCEEDED/REFUNDED → note "This payment has ended, so its order number and attempts stay as they are. …" (SUCCEEDED adds "Refund is the only change left.").
- Attempts on an open payment: each row has `select[name=result]` (SUBMITTED/SUCCEEDED/FAILED) + "Save" and "Delete" (confirm); below "Add attempt" (provider select from catalog in routing order + result + "Add attempt"), plus hint "Changing an attempt doesn't change the payment's status. To settle a stuck payment, use Resolve by hand."

- [ ] **Step 1: Write tests**: `adminCreatesPaymentByHand` (merchant with stripe, 12.50 USD → redirect to card, status PROCESSING, flash mentions Stripe), `createRejectsCurrencyNoProviderTakes` (merchant with only liqpay, EUR → form with error), `adminChangesReferenceWhileOpen`, `attemptsCanBeAddedChangedAndDeletedWhileOpen`, `settledPaymentRefusesEveryCorrection` (SUCCEEDED payment: reference/attempt add/change/delete all → flash "has ended", DB unchanged — Review Focus 2), `onlyFailedPaymentsCanBeDeleted`.
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** `-Dit.test=AdminPaymentPagesIT` → green.
- [ ] **Step 5: Commit** `Let admins correct open payments and delete failed ones`.

### Task 8: Scheduling status

**Files:**
- Create: `scheduling/SchedulingStatus.java`, `scheduling/JobStatus.java`, `scheduling/ProviderHealth.java`, `scheduling/DailySummary.java` (all public)
- Test: `src/test/java/ukma/jpay/scheduling/SchedulingStatusTest.java` (unit, next-run math), `SchedulingStatusIT.java` (reads shedlock/snapshot/summary rows)

**Interfaces:**
- Produces:
  - `public record JobStatus(String key, String name, String description, Instant lastRun, String lastRunOn, Instant nextRun, Duration every)`; keys/names/descriptions:
    `providerHealth` "Provider health" "Counts each provider's attempts and failures in the last hour"; `retrySweep` "Retry sweep" "Queues failed payments to try again"; `dailySummary` "Daily summary" "Counts today's payments by result"; `staleMonitor` "Stale payment check" "Warns in the log about payments waiting on a provider too long"; `auditRetention` "Audit cleanup" "Deletes audit records older than the retention period"; `paymentReport` "Payment report" "Logs how many payments are in each status". The first three read `shedlock` (`providerHealthSnapshot`, `failedPaymentRetrySweep`, `dailyPaymentSummary`); others have `lastRun == null`. `nextRun` from `CronExpression.parse(cron).next(now in system zone)`; `paymentReport` has `nextRun == null`, `every = jpay.scheduling.payment-report.rate`.
  - `public record ProviderHealth(String providerId, long attempts, long failed, Instant windowStart, Instant computedAt)`.
  - `public record DailySummary(LocalDate date, long payments, long succeeded, long failed, Instant computedAt)`.
  - `SchedulingStatus`: `List<JobStatus> jobs(Instant now)`, `List<ProviderHealth> latestHealth()` (rows of the latest `computed_at` per provider), `Optional<DailySummary> latestDailySummary()`, `long retryQueueSize()`.
- Cron/rate properties and defaults: copy from each job's `@Scheduled` (see `scheduling/*Job.java`).

- [ ] **Step 1: Unit test** `nextRunFollowsTheCron`: providerHealth cron `0 */15 * * * *`, now 14:16:00 → next 14:30:00; `auditRetention` `0 0 3 * * *` at 14:16 → next day 03:00; `paymentReport` → nextRun null, every PT30S.
- [ ] **Step 2: IT** `readsLatestRowsAndLocks`: insert shedlock row for `providerHealthSnapshot` + two snapshot batches → `latestHealth()` returns only the newer batch; `jobs()` has lastRun for providerHealth; empty tables → empty/Optional.empty/0.
- [ ] **Step 3: Run** → FAIL. **Step 4: Implement** with `JdbcClient` (shedlock times are DB time `TIMESTAMP(3)` without zone: read as `Timestamp` → `Instant`). **Step 5: Run** → green, `ModularityTest` green.
- [ ] **Step 6: Commit** `Expose background job status for the admin overview`.

### Task 9: Audit log page

**Files:**
- Create: `audit/AuditTrail.java`, `AuditEntry.java`, `AuditFilter.java`, `AuditActionLabels.java`, `audit/web/AuditPageController.java`, `templates/admin/audit/list.html`
- Modify: `audit/AuditLogRepository.java` (+ `JpaSpecificationExecutor<AuditLogEntity>`, `@Query distinct action`, `@Query distinct username`)
- Test: `audit/AuditActionLabelsTest.java`, `integration/AuditPageIT.java`

**Interfaces:**
- Produces:
  - `public record AuditFilter(String action, String username, boolean failedOnly)` (blank → null).
  - `public record AuditEntry(long id, Instant occurredAt, String username, String action, String label, String arguments, String result, boolean failed, String failure)`.
  - `public class AuditTrail`: `Page<AuditEntry> search(AuditFilter filter, int page)` (size 50, `occurredAt desc, id desc`, page clamped ≥ 0), `List<AuditEntry> recent(int limit)`, `List<String> actions()`, `List<String> usernames()`.
  - `public final class AuditActionLabels { static String label(String action) }`: CHECKOUT_OPEN "Opened a checkout", CHECKOUT_PAY "Paid on the checkout page", MERCHANT_CREATE "Created a merchant", MERCHANT_UPDATE "Changed a merchant", MERCHANT_DELETE "Deleted a merchant", MERCHANT_API_KEY_ISSUE "Issued an API key", PAYMENT_CREATE "Created a payment", PAYMENT_UPDATE_REFERENCE "Changed an order number", PAYMENT_DELETE "Deleted a payment", PAYMENT_UPDATE_STATUS "Recorded a provider's answer", PAYMENT_RESOLVE "Resolved a stuck payment", PAYMENT_REFUND "Refunded a payment", PROVIDER_CREATE "Added a provider", PROVIDER_UPDATE "Changed a provider", PROVIDER_DELETE "Deleted a provider", ATTEMPT_CREATE "Added an attempt", ATTEMPT_UPDATE_RESULT "Changed an attempt", ATTEMPT_DELETE "Deleted an attempt", USER_CREATE "Created a user", USER_PASSWORD_RESET "Reset a password", USER_SET_ENABLED "Enabled or disabled a user", USER_PASSWORD_CHANGE "Changed their password", ADMIN_CREATE "Created an administrator", ADMIN_SET_PASSWORD "Set an administrator's password"; unknown → the code itself.
  - `GET /admin/audit?action=&user=&failed=true&page=` → model `entries` (Page), `filter`, `actions` (code → label), `usernames`, `retention` (`jpay.scheduling.audit-retention.max-age`, rendered via `PageUi.duration`-like "30 days").
- Template: filter bar (selects with `data-autosubmit` + `.js-hide` Show button, checkbox "Failed only"), table When / Who / What / Details / Outcome; Details = first 120 chars of arguments + `<details><summary>All details</summary>` with arguments/result/failure in `.mono`; Outcome = `pill pill-succeeded` "DONE" or `pill pill-failed` "FAILED" + failure message; "Newer"/"Older" links keep filters; empty → "No records match these filters." + "Show all records".

- [ ] **Step 1: Unit** `AuditActionLabelsTest`: known label, unknown code passthrough.
- [ ] **Step 2: IT** `AuditPageIT`: perform an audited change (create merchant via service as admin), `GET /admin/audit` shows "Created a merchant"; `?action=MERCHANT_CREATE` shows only that action; `?failed=true` shows only failures (provoke one: duplicate merchant email via service, catch exception); `?action=NOPE&user=ghost&page=-3` → 200 with "No records match" (Review Focus 5).
- [ ] **Step 3: Run** → FAIL. **Step 4: Implement.** **Step 5: Run** → green.
- [ ] **Step 6: Commit** `Add the audit log page to the admin panel`.

### Task 10: Overview

**Files:**
- Create: `admin/RouteMap.java`, `templates/admin/overview.html` (full)
- Modify: `admin/AdminOverviewController.java`
- Test: `src/test/java/ukma/jpay/admin/RouteMapTest.java`, `integration/AdminOverviewIT.java`

**Interfaces:**
- Consumes: `MerchantService.list()`, `ProviderCatalog` (routing order, currencies), `PaymentService.list()` + `Payment.stuckFor`, `SchedulingStatus`, `AuditTrail.recent(6)`.
- Produces `RouteMap` (`public record`): `static RouteMap of(List<Merchant> merchants, List<PaymentProvider> providers)`; fields `int width` (572), `int height`, `Hub hub(int x, int y)`, `List<MerchantNode> merchants` (name, initials source, tone source, currency, providerCount, `int y`, `String wire`), `int hiddenMerchants`, `List<ProviderNode> providers` (id, name, `int rank` 1-based, `int y`, `String wire`). Geometry: ROW = 72, PAD = 24, at most 6 merchants shown; `height = max(rowsLeft, rowsRight, 2) * ROW + 2 * PAD`; a column of n rows starts at `(height - n*ROW)/2`, row i centre `start + i*ROW + ROW/2`; hub at (250, height/2), r = 34; merchant wire `M160 y H170 C194 y 188 hy 212 hy H216`; provider wire `M284 hy H296 C326 hy 316 y 346 y H352`.
- Overview copy: summary "JPay routes **N merchants** through A and B." + (if health) " In the last hour providers got **X attempts** and turned down Y." + (if stuck) amber link "K payment(s) has/have waited over 30 min." → `/admin/payments?status=attention`; provider text "1st choice" / "2nd choice" …, currencies "EUR, USD", health "2 of 42 failed" (amber when failed > 0) / "None of 18 failed" / "No attempts in the last hour" / "Not checked yet"; Needs you empty "Nothing needs you. No payment has waited at its provider for over 30 min."; jobs table columns Job / What it does / Last run ("14:15 on jpay-2", "Not run yet", "Runs on every instance, not recorded") / Next run ("14:30", "Every 30 s") / Latest result (providerHealth → "Stripe 2 of 42 failed, LiqPay none of 18"; dailySummary → "14 payments today, 9 succeeded, 2 failed"; retrySweep → "3 failed payments queued" / "Nothing queued"; others "—"); Latest changes: time, who, label, link "Open the audit log".

- [ ] **Step 1: Unit `RouteMapTest`**: `twoAndTwo` (height 192, merchant ys [60,132], provider ys [60,132], hub y 96, first merchant wire `M160 60 H170 C194 60 188 96 212 96 H216`), `threeMerchantsOneProvider` (height 264, provider y 132), `moreThanSixMerchantsAreCounted` (8 → 6 nodes, hidden 2), `noMerchants` (height 192, empty merchants, providers still placed).
- [ ] **Step 2: IT `AdminOverviewIT`**: `showsStuckPaymentAndJobs` (make a PROCESSING payment with `created_at` set 2 h back via JdbcClient → page contains "Needs you", its amount, link to `/admin/payments/{id}`, and "Provider health", "Audit cleanup"), `showsLatestChanges` (after an audited action → its label appears), `railCountsStuckPayments` (`.rail-count` present with the number).
- [ ] **Step 3: Run** → FAIL. **Step 4: Implement.** **Step 5: Run** unit + IT + `ModularityTest` → green.
- [ ] **Step 6: Commit** `Show system status on the admin overview`.

### Task 11: Docs

**Files:** `DESIGN.md` (6.1 header without Users + Admin panel link; 6.2 badge; 6.12 refund and corrections moved to admin; 6.13 users at `/admin/users`; 6.16 keys at `/admin/merchants`; new **6.17 Адмінка** describing rail, tokens, Overview, payments corrections, merchants/providers/audit, responsive and dark rules, the mono exception; token block gets `--rail-*`), `docs/REPORT.md`, `docs/CHECKOUT_REPORT.md`, `docs/DEPLOY_REPORT.md` (replace `/users`, `/merchants/new`, refund URLs).

- [ ] **Step 1: Edit docs** (Ukrainian, same tone). **Step 2:** `grep -rn '"/users\|/merchants/new\|/payments/{id}/refund' docs DESIGN.md` → only intentional mentions. **Step 3: Commit** `Describe the admin panel in the docs`.

### Task 12: Visual QA and full verification

- [ ] **Step 1:** Run the app (`compose.dev.yaml` DB + `spring-boot:run` with demo profile), screenshot every admin page at 1440 px and 390 px in light and dark (`--force-dark-mode`), plus operator payments/merchants. Fix visual issues against DESIGN.md and the mockup.
- [ ] **Step 2:** `./mvnw -B verify` → all green; report counts vs baseline (197 unit / 123 IT).
- [ ] **Step 3:** Fresh-reviewer pass over the whole branch diff; fix real findings.
- [ ] **Step 4: Commit** fixes `Polish the admin panel`.
