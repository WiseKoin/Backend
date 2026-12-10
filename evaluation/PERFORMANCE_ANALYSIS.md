# WiseKoin Engineering & Performance Analysis

_Analysis date: 2026-12-10. Scope: `WiseKoin/Backend` (Spring Boot) and `WiseKoin/Frontend` (Android)._

This report is based on the actual source code and on measurements taken on a local development
machine. Every number below was measured unless it is explicitly marked as an estimate or as not
yet measured.

## Contents

1. [Test environment and method](#1-test-environment-and-method)
2. [Architecture overview](#2-architecture-overview)
3. [Available metrics and how to measure them](#3-available-metrics-and-how-to-measure-them)
4. [Existing optimizations](#4-existing-optimizations)
5. [Bottlenecks and root causes](#5-bottlenecks-and-root-causes)
6. [Implemented fixes](#6-implemented-fixes)
7. [Results: before and after](#7-results-before-and-after)
8. [Remaining recommendations](#8-remaining-recommendations)
9. [Benchmarking and validation plan](#9-benchmarking-and-validation-plan)
10. [CV-ready achievements](#10-cv-ready-achievements)

---

## 1. Test environment and method

| Item | Value |
|---|---|
| Machine | Windows 11 laptop (development machine, not production hardware) |
| Database | Local PostgreSQL 18 |
| Backend | Spring Boot 4.1.1 on Java 21, started with `mvn spring-boot:run` |
| Settings | `JPA_SHOW_SQL=true` (to count SQL statements), `RATE_LIMIT_ENABLED=false` |
| Client | Python harness on the same machine (`urllib`, no keep-alive) |
| Latency | 10 warm-up requests, then 60 sequential requests; p50, p95 and mean |
| Throughput | 8 threads × 60 requests (stats: 8 × 20) |
| Repetitions | Final before/after comparison: median of 3 runs per side |

### Datasets

| Dataset | Contents |
|---|---|
| Seeded demo account | 1 user, 4 wallets, 329 transactions over 2026, 3 goals, 3 debts |
| Load test | 1 user with **50,000 transactions** (2024–2026) plus 10 users with 20,000 each: **250,740 rows**, 37 MB table |

The synthetic load-test data was inserted with `generate_series` and removed after measurement.

> **Interpretation.** The machine is a laptop, so absolute milliseconds are not production SLAs.
> Relative changes (percentages, multipliers, query counts) measured on the same machine and
> dataset are reliable for before-and-after comparisons. Repeat on production-like infrastructure
> before quoting absolute latencies.

---

## 2. Architecture overview

| | Backend | Android |
|---|---|---|
| Stack | Spring Boot 4.1.1, Java 21, Spring Data JPA/Hibernate, PostgreSQL (Neon), Flyway, JWT, Sentry, Google Gemini | Kotlin, Jetpack Compose (Material 3), MVVM + StateFlow, Retrofit/OkHttp, CameraX, Sentry |
| Size | 178 Java files, 10,634 lines | 19,019 lines of Kotlin |
| Tests | 126 `@Test` methods (120 before this work) | 69 `@Test` methods |
| Commits | 54 total; 42 by Tran Thien Phuc | Majority of post-September work by Tran Thien Phuc |

### Request and data flow

- **Authentication:** stateless JWT with rotating refresh tokens. `JwtAuthenticationFilter`
  validates the token and loads the user on every request.
- **Ledger:** `TransactionService` writes transactions and publishes `TransactionCreated`,
  `TransactionUpdated` and `TransactionDeleted` events. `WalletEventListener`, `GoalEventListener`
  and `DebtEventListener` update balances, goals and debts in the same database transaction
  (`@TransactionalEventListener(phase = BEFORE_COMMIT)`).
- **AI ingestion:** receipt and voice uploads are validated by `AiMediaIngestionService`,
  de-duplicated by `AiIngestionRequestService`, and sent to Gemini through
  `AiProviderResilience`.
- **Android:** `WalletViewModel` loads the dashboard; `RetrofitClient` handles authentication
  and token refresh.

### Authorship

All optimizations in [section 4](#4-existing-optimizations) were introduced in commits authored
by Tran Thien Phuc between September and October 2026, confirmed with `git log -S`. The exception
is the Docker JVM memory setting (`-Xmx384m`), committed by teammate LeBao-06.

The fixes in [section 6](#6-implemented-fixes) were implemented on 2026-12-10 with AI
assistance, under Tran Thien Phuc's direction, and build on that original design.

---

## 3. Available metrics and how to measure them

| Metric | Where it lives | How to measure |
|---|---|---|
| API latency (p50/p95) and throughput | `TransactionController`, `WalletController`, and other controllers | Python harness used here; k6, JMeter or wrk for CI and staging |
| SQL statements per request | Hibernate | `JPA_SHOW_SQL=true` with log counting (used here); Hibernate `generate_statistics` or `datasource-proxy` for automated assertions |
| Database execution plan and time | PostgreSQL | `EXPLAIN (ANALYZE, BUFFERS)` (used here); `pg_stat_statements` in production |
| Correctness under concurrency | `WalletService.updateBalance` | Parallel HTTP requests against one wallet (used here); Testcontainers integration test for CI |
| APK size and composition | `app/build.gradle.kts` (R8) | Unsigned release builds with R8 on and off, inspected with `zipfile` (used here); Android Studio APK Analyzer |
| Network cost per screen | `WalletViewModel.loadTransactionReport` | Replaying the client's request loop (used here); OkHttp `EventListener` on a device |
| AI latency and cost | `/api/receipts`, `/api/voice`, `GeminiAiExtractionClient` | **Not measured.** Use Sentry performance traces and count Gemini calls versus duplicates suppressed. |
| Container image size and memory | `Dockerfile` | **Not measured** (Docker Desktop was off). Use `docker images` and `docker stats`. |
| Android startup and memory | App | **Not measured.** Use `adb shell am start -W` and the Android Studio memory profiler. |
| Backend startup | Spring Boot log | 13–36 s with `mvn spring-boot:run` (includes Maven overhead; not representative). Measure a packaged JAR or container instead. |

---

## 4. Existing optimizations

| # | Optimization | Location | How it works | Evaluation |
|---|---|---|---|---|
| 1 | **N+1 prevention with entity graphs** | `TransactionRepository` (`@EntityGraph(attributePaths = {"wallet", "category", "debt", "goal", "destinationWallet"})`); every `@ManyToOne` is `FetchType.LAZY` | Associations are lazy by default, and the queries that render transactions join all five associations into one `SELECT` | **Verified effective.** A page of 10 or 100 transactions costs a constant 3 SQL statements (user lookup, joined page query, count). |
| 2 | **R8 code and resource shrinking** | `app/build.gradle.kts`: `isMinifyEnabled = true`, `isShrinkResources = true`, `proguard-android-optimize.txt` | Removes unused code and resources and optimizes bytecode | **Verified effective.** See [section 7.4](#74-android-release-build-size-r8). |
| 3 | **Idempotent transaction creation** | `TransactionService.createIdempotently`, unique index `uk_transactions_user_idempotency` | Stores a SHA-256 hash of the `Idempotency-Key`, locks the user row (`PESSIMISTIC_WRITE` via `UserRepository.findByIdForUpdate`), returns the original result on replay, and rejects reuse of a key with a different payload | Functional; prevents double-recording on retries. Benefit not quantified. |
| 4 | **AI provider resilience** | `AiProviderResilience`, `GeminiAiExtractionClient` | Retries only on 429, 5xx and I/O errors, with capped exponential backoff. Per-provider circuit breaker (closed, open, half-open probe) and a fallback model. | Solid design. Weaknesses: no jitter on backoff; retries sleep on the request thread. |
| 5 | **Duplicate AI-call suppression** | `AiIngestionRequestService`; unique `(user_id, source, media_fingerprint, fingerprint_date)` | The same media fingerprint cannot start a second extraction on the same day | Avoids repeat paid Gemini calls. Savings depend on traffic; not quantified. |
| 6 | **Header-only media validation** | `AiMediaIngestionService` | Reads JPEG/WebP dimensions and MP4 `mvhd` duration from headers without decoding the file; rejects oversize media early | Cheap, bounded validation. The server does not downscale images. |
| 7 | **Lock-free in-memory rate limiter** | `RateLimitService`, `RateLimitFilter` | Fixed-window counters in a `ConcurrentHashMap`, one atomic `compute` per request, expired windows swept every 1,024 requests | O(1) per request. Single-instance only; a fixed window can admit up to 2× the limit across a window boundary. |
| 8 | **Single-flight token refresh** | `RefreshTokenAuthenticator` in `RetrofitClient.kt` | Concurrent 401 responses share one refresh under a lock, reuse a token already refreshed by another request, rotate both tokens atomically, and never retry more than once | Correct and tested (3 tests, including the concurrent case). |
| 9 | **Parallel, de-duplicated dashboard loading** | `WalletViewModel.startRefresh`, `loadTransactionReport` | Wallets, recent transactions and stats load as 3 parallel requests (`async`/`awaitAll`); a running refresh is not restarted; a request id discards stale report responses | Effective. Speed-up not quantified. |
| 10 | **Transactional balance events** | `WalletEventListener` (`BEFORE_COMMIT`) | Balance changes commit or roll back together with the ledger entry | Atomic with the transaction, but **not safe under concurrency** before this work. See [section 5.1](#51-lost-wallet-balance-updates-fixed). |

---

## 5. Bottlenecks and root causes

### 5.1 Lost wallet-balance updates (fixed)

- **Location:** `WalletService.updateBalance`.
- **Root cause:** read-modify-write. The balance was loaded, `amount` added in Java, and the
  entity saved, with no row lock and no `@Version`. Concurrent transactions read the same
  starting balance and the last writer won. Only idempotent creates were serialized, through the
  user-row lock; updates, deletes, goal funding, debt repayments and key-less creates were not.
- **Evidence (old code):**

  | Concurrent 1,000 VND expenses | Succeeded | Expected balance drop | Actual drop | Lost updates |
  |---|---|---|---|---|
  | 50 | 50 | 50,000 | 5,000–6,000 | 44–45 (**88–90%**) |
  | 100 | 100 | 100,000 | 34,000 | 66 (**66%**) |
  | 5 (3 runs) | 5 | 5,000 | 1,000–2,000 | 3–4 of 5 |

- **Real-world triggers:** a double-tap, two devices at once, or the recurring-transaction job
  running alongside a user action.

### 5.2 Missing transaction indexes (fixed)

- **Location:** `transactions` table; queries
  `findAllByUserIdOrderByTransactionDateDesc`, specification filters, and yearly stats.
- **Root cause:** no index on `(user_id, transaction_date)`. The only index with `user_id`
  first was the unique `(user_id, idempotency_key_hash)`. PostgreSQL therefore bitmap-scanned and
  sorted **every** row a user owned to return one page, then counted them all.
- **Also:** foreign keys `wallet_id`, `category_id`, `goal_id` and `debt_id` were unindexed
  (PostgreSQL does not index foreign keys automatically), which slows `existsByWalletId`,
  `existsByCategoryId`, `existsByGoalId`, `existsByDebtId` and `findAllByGoalId`.
- **Evidence:** `EXPLAIN ANALYZE` of the latest-10 query for the 50,000-row user showed a bitmap
  heap scan over 50,000 rows with a top-N heapsort (15.1 ms). The endpoint degraded from 33 ms
  to 176–213 ms p50, and throughput collapsed to 9.6–10.6 req/s.

### 5.3 Yearly stats loaded every entity (fixed)

- **Location:** `TransactionService.getYearlyStats`.
- **Root cause:** `findAllByUserIdAndTransactionDateBetween` loaded every transaction of the
  year with five joined associations, then grouped and summed in Java streams to produce 12 pairs
  of totals.
- **Evidence:** 16,606 rows (≈1.9 MB of row data) hydrated per request; 409–437 ms p50 and
  4.0–5.2 req/s at 50,000 transactions. In `EXPLAIN ANALYZE` the full fetch took 46–76 ms
  against 21–25 ms for an aggregate; the remaining time was Hibernate hydration.
- **Minor bug:** the year ended at `23:59:59`, excluding transactions in the final fraction of a
  second.

### 5.4 Expenses screen downloads the full history (open)

- **Location:** `WalletViewModel.loadTransactionReport` (`REPORT_PAGE_SIZE = 100`); the Expenses
  screen defaults to `TransactionReportPeriod.ALL_TIME`.
- **Root cause:** the client pages through every transaction to draw one chart, with deeper
  `OFFSET`s getting slower.
- **Evidence (client loop replayed, old code, no index):**

  | Account | Requests | Data | Wall time |
  |---|---|---|---|
  | 329 transactions | 4 | 0.08 MB | 0.1 s |
  | 50,000 transactions | **501** | **13.82 MB** | **119.9 s** |

### 5.5 Per-request user lookup (open)

- **Location:** `JwtAuthenticationFilter`, which calls `customUserDetailsService.loadUserByUsername`.
- **Effect:** every authenticated request runs `select … from users where email = ?`. The wallets
  endpoint uses 2 statements where 1 would do, and the transaction list uses 3 where 2 would do.
- **Trade-off:** the lookup also rejects tokens of deleted users immediately.

### 5.6 Native libraries dominate the optimized APK (open)

- `libsentry.so` (Sentry NDK) ships for 4 ABIs: **3.26 MB, 42% of the 7.74 MB APK**.
- The `x86` and `x86_64` copies (≈1.95 MB) only run on emulators.

### 5.7 Full-resolution receipt uploads (open)

- **Location:** `ScanReceiptScreen`. `ImageCapture` uses `CAPTURE_MODE_MINIMIZE_LATENCY` with no
  target resolution, and the photo is uploaded without downscaling.
- **Effect:** larger uploads and Gemini payloads; photos can exceed the server's 5 MB limit.
  Not measured.

### 5.8 Development database schema drift (open)

- The dev database was first created by Hibernate `ddl-auto`, then baselined by Flyway at V7, so
  V0–V7 never ran. V2's `idx_transactions_destination_wallet_id` was missing, and the
  `refresh_tokens` foreign key does not cascade.
- V14 recreates the V2 index with `IF NOT EXISTS`. The cascade behaviour is still drifted.

---

## 6. Implemented fixes

Branch: `perf/atomic-balance-indexes-stats` (backend).

### 6.1 Atomic wallet-balance updates

- `WalletRepository.adjustBalance(walletId, delta)`: one conditional JPQL update,
  `update Wallet set balance = balance + :delta where id = :walletId and balance + :delta >= 0`,
  returning the number of rows updated.
- `WalletService.updateBalance`: skips zero changes; if no row was updated, throws
  `ResourceNotFoundException` when the wallet does not exist, otherwise
  `InsufficientBalanceException`. No read, no Java arithmetic, no `save`.
- `WalletService.applyBalanceChanges(Map<Long, BigDecimal>)`: applies changes in ascending wallet
  id order (`TreeMap`), so two concurrent multi-wallet updates cannot deadlock.
- `WalletEventListener`: nets old and new effects per wallet before applying them. Editing a
  transaction is one net change, so a valid edit is no longer rejected because the old effect is
  reversed before the new one is applied.

### 6.2 Query indexes (`V14__add_transaction_query_indexes.sql`)

```sql
CREATE INDEX IF NOT EXISTS idx_transactions_user_date ON transactions (user_id, transaction_date DESC);
CREATE INDEX IF NOT EXISTS idx_transactions_wallet_id ON transactions (wallet_id);
CREATE INDEX IF NOT EXISTS idx_transactions_category_id ON transactions (category_id);
CREATE INDEX IF NOT EXISTS idx_transactions_goal_id ON transactions (goal_id) WHERE goal_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_transactions_debt_id ON transactions (debt_id) WHERE debt_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_transactions_destination_wallet_id ON transactions (destination_wallet_id);
```

The migration is append-only and idempotent. It took about 2 s to build at 250,740 rows. For a
much larger production table, consider `CREATE INDEX CONCURRENTLY` outside a transaction.

### 6.3 Yearly stats aggregated in SQL

- `TransactionRepository.sumByMonth(...)`: one `GROUP BY extract(month from transactionDate)`
  query with conditional sums, returning a `MonthlyTotals` projection. Goal funding (a `TRANSFER`
  linked to a goal) counts as expense; wallet-to-wallet transfers are excluded, matching the
  previous semantics.
- `TransactionService.getYearlyStats`: maps up to 12 rows and fills empty months with zero. The
  range is `[1 Jan, 1 Jan next year)`, which fixes the end-of-year boundary bug.

### 6.4 Tests

| Test | Covers |
|---|---|
| `WalletServiceBalanceTest` (new, 5 tests) | Atomic update with no read or save; insufficient balance; missing wallet; zero change skipped; ascending-id ordering |
| `TransactionCompensationListenerTest` (updated, +1 test) | Net change applied once for a same-wallet edit; transfers and deletes produce the correct per-wallet changes |
| `TransactionServiceStatsTest` (rewritten) | Exact query bounds and types, mapping of database totals, zero-fill for empty months |

Result: `./mvnw test` passes all **126 tests**; `./mvnw spotless:check` is clean.

### 6.5 Correctness check against the real database

The demo account's 2026 stats were computed in SQL with the old semantics before the change, then
compared with the new endpoint: **all 12 months matched exactly**.

---

## 7. Results: before and after

Same machine, same 50,000-transaction user in the same 250,740-row table. "Before" is the
`main` branch (`d81a4e0`) without the V14 indexes; "after" is the fix branch with V14. Medians of
3 runs.

### 7.1 Latency and throughput

| Endpoint / metric | Before | After | Change |
|---|---|---|---|
| Transaction history (latest 10), p50 | 212.6 ms | 31.4 ms | **−85.2%** |
| Transaction history (latest 10), p95 | 277.2 ms | 34.6 ms | **−87.5%** |
| Transaction history throughput (8 threads) | 9.6 req/s | 131.6 req/s | **13.7×** |
| Report page (100 rows), p50 | 207.2 ms | 31.4 ms | **−84.8%** |
| Yearly stats, p50 | 436.7 ms | 31.2 ms | **−92.9%** |
| Yearly stats, p95 | 634.6 ms | 44.7 ms | **−93.0%** |
| Yearly stats throughput (8 threads) | 4.4 req/s | 119.4 req/s | **27×** |
| Rows loaded per stats request | 16,606 entities | ≤12 aggregate rows | **−99.9%** |
| SQL statements: history / stats | 3 / 2 | 3 / 2 | Unchanged |

Individual runs:

| Run | Before: history p50 · req/s | Before: stats p50 · req/s | After: history p50 · req/s | After: stats p50 · req/s |
|---|---|---|---|---|
| 1 | 234.3 ms · 9.2 | 436.7 ms · 4.4 | 43.8 ms · 120.2 | 31.2 ms · 131.0 |
| 2 | 212.6 ms · 9.6 | 458.2 ms · 4.4 | 31.4 ms · 131.6 | 31.3 ms · 114.1 |
| 3 | 190.2 ms · 9.7 | 436.7 ms · 4.0 | 31.0 ms · 136.1 | 30.7 ms · 119.4 |

Database plan for the latest-10 query (`EXPLAIN ANALYZE`): **15.1 ms → 0.25 ms**, from a bitmap
heap scan plus top-N sort over 50,000 rows to an index scan reading 10 rows.

### 7.2 Concurrency correctness

| Scenario | Before | After |
|---|---|---|
| 50 parallel 1,000 VND expenses on one wallet | 45 of 50 updates lost (90%) | **0 lost** |
| 100 parallel expenses | 66 of 100 lost (66%) | **0 lost** |
| 5 parallel expenses (3 runs) | 3–4 of 5 lost per run | **0 lost** |
| Total | — | **0 lost across 165 concurrent requests** |
| 20 parallel 1,000 VND expenses on a 10,000 VND wallet | — | 10 accepted (200), 10 rejected (400), final balance **exactly 0** |

### 7.3 Baseline at small scale (seeded demo account, 329 transactions, old code)

| Endpoint | SQL | p50 | p95 | Response size |
|---|---|---|---|---|
| Wallets | 2 | 17.9 ms | 36.0 ms | 316 B |
| Latest 10 transactions | 3 | 33.2 ms | 50.2 ms | 2.9 KB |
| Report page (100 rows) | 3 | 24.8 ms | 38.9 ms | 25.9 KB |
| Yearly stats | 2 | 30.8 ms | 47.3 ms | 976 B |
| Goals / debts | 2 | 16.2 / 16.0 ms | 29.4 / 31.5 ms | <1 KB |

Throughput: 250 req/s (latest 10), 120 req/s (stats). At this size the bottlenecks are
invisible. They only appear as data grows, which is why the load test was needed.

### 7.4 Android release build size (R8)

Two unsigned release builds from the same commit, identical except for R8 code and resource
shrinking:

| Component | R8 off | R8 on | Change |
|---|---|---|---|
| **Total APK** | 21,321,379 B (21.32 MB) | 7,742,059 B (7.74 MB) | **−63.7%** |
| DEX, uncompressed | 54.42 MB (6 files) | 5.30 MB (2 files) | **−90.3%** |
| DEX, compressed | 15.80 MB | 2.61 MB | −83.5% |
| Resource files | 379 | 230 | −39% |
| `resources.arsc` | 0.78 MB | 0.47 MB | −40% |
| Native libraries | 3.54 MB | 3.54 MB | 0% |

The published v1.0.1 release APK is 7,754,431 B, consistent with these measurements.

---

## 8. Remaining recommendations

| Priority | Change | Expected impact / evidence | Effort | Trade-off |
|---|---|---|---|---|
| P1 | **Server-side expense summary endpoint**; default the Expenses report to "This month" | 501 requests / 13.8 MB / 120 s → about 1 request and a few KB for a 50k-transaction user | Medium | API change in backend and Android |
| P2 | **Avoid the per-request user lookup**: trust id and email from the JWT, or cache the user for about 60 s | Wallets 2 → 1 SQL statement (−50%); list 3 → 2 (−33%) | Small | Deleted users' tokens stay valid until expiry (15 min by default) |
| P2 | **`Slice` or keyset pagination** instead of `Page` with `COUNT` | Removes the 9–16 ms count at 50k rows and deep-`OFFSET` slowdown | Medium | No total page count |
| P2 | **ABI filters** (`arm64-v8a`, `armeabi-v7a`) or per-ABI splits | About −1.95 MB (≈25%) on the sideloaded APK | Small | No x86 emulator support in release builds |
| P2 | **Downscale receipts on the device** (e.g. 1600 px long edge, JPEG quality 85) | Smaller uploads, faster and cheaper AI calls, no 5 MB rejections; measure bytes and Sentry traces | Small | Check OCR accuracy against the evaluation corpus |
| P3 | **Backoff jitter**; `spring.threads.virtual.enabled=true` | Avoids synchronized retry storms; retry sleeps stop holding platform threads | Small | Load-test virtual threads first |
| P3 | **Share wallet data across tabs** (shared ViewModel or repository cache) | Fewer duplicate wallet requests; count with an OkHttp `EventListener` | Medium | Cache invalidation |
| P3 | **Distributed rate limiting** (e.g. Redis) | Correct limits with more than one backend instance | Medium | New dependency |
| P3 | **Rebuild the dev database from migrations**; set `JPA_DDL_AUTO=validate` | Removes schema drift (non-cascading `refresh_tokens` foreign key) | Small | None |
| P3 | **Testcontainers concurrency test** for wallet balances | Locks in the 0-lost-updates result in CI | Medium | Requires Docker in CI |

---

## 9. Benchmarking and validation plan

1. **Version the harness.** Commit the benchmark script and the synthetic-data SQL (50k-row user
   plus 250k rows total) so every change runs against the same baseline.
2. **Measure in triples.** Run each scenario at least 3 times and report median p50, p95 and
   requests per second.
3. **Change one variable at a time.** Re-run the identical scenario after each fix.
4. **Assert in CI:**
   - SQL statement counts per endpoint (fail on N+1 regressions);
   - zero lost balance updates under concurrency (Testcontainers);
   - an APK size budget that fails the build on unexpected growth.
5. **Confirm in production:** use Sentry performance traces for real p95 latency, and measure
   AI latency plus Gemini calls avoided by duplicate detection.

### Reproducing these measurements

| Step | Command or tool |
|---|---|
| Start the backend with SQL logging | Set `JPA_SHOW_SQL=true` and `RATE_LIMIT_ENABLED=false`, then `./mvnw spring-boot:run` |
| Generate load-test data | Register 11 users via `/api/auth/register`, then insert transactions with `generate_series` |
| Latency, SQL counts, throughput | Python harness: warm-up, 60 sequential requests, 8 × 60 concurrent requests |
| Database plans | `EXPLAIN (ANALYZE, BUFFERS)` on the generated SQL |
| Concurrency | N parallel `POST /api/transactions` of 1,000 VND on one wallet; compare expected and actual balance drop |
| APK size | `./gradlew assembleRelease` with R8 on and off; inspect the APK as a ZIP archive |

---

## 10. CV-ready achievements

### Verified: implemented and measured

- Found and fixed a race condition that silently lost **up to 90% of concurrent wallet-balance
  updates**, replacing read-modify-write with atomic conditional SQL updates. Concurrency tests
  confirmed **0 lost updates across 165 parallel requests** and no overdrafts.
- Reduced transaction-history API latency by **85% (213 → 31 ms p50)** and increased throughput
  **13.7× (9.6 → 132 req/s)** at 50,000 transactions per user by adding a composite
  `(user_id, transaction_date)` index identified with `EXPLAIN ANALYZE`.
- Moved monthly analytics from in-memory Java aggregation to a single SQL `GROUP BY`, cutting
  endpoint latency by **93% (437 → 31 ms p50)** and increasing throughput **27×**, while loading
  at most 12 aggregate rows instead of about 16,600 entities per request.
- Configured R8 code and resource shrinking for Android release builds, reducing APK size by
  **64% (21.3 MB → 7.7 MB)** and compiled bytecode by **90% (54.4 MB → 5.3 MB)**.
- Eliminated N+1 queries in the transaction API with JPA entity graphs and lazy associations,
  keeping each paginated request at **a constant 3 SQL statements regardless of page size**.
- Built a GitHub Actions release pipeline (lint, unit tests, R8, `apksigner` verification,
  SHA-256 checksums) that publishes signed APK and AAB files to GitHub Releases.

### Implemented, benefit not yet quantified

- Designed idempotent transaction creation (hashed `Idempotency-Key`, per-user pessimistic lock,
  conflict detection) so client retries cannot double-record money.
  _To quantify: replay N retries and report 0 duplicates._
- Built a fault-tolerant Gemini integration with capped exponential backoff, a half-open circuit
  breaker, model fallback, and fingerprint-based suppression of duplicate paid AI calls.
  _To quantify: Sentry traces and a count of duplicate calls avoided._
- Implemented a lock-free O(1) fixed-window rate limiter and a single-flight token-refresh
  authenticator, both covered by unit tests.
- Parallelized dashboard loading into 3 concurrent requests with duplicate-refresh suppression
  and stale-response protection.
  _To quantify: sequential versus parallel load time on a device._

### Potential: claim only after implementing and re-measuring

- Replace the full-history download behind the Expenses chart (501 requests, 13.8 MB, 120 s at
  50,000 transactions) with a server-side summary.
- Remove the per-request user lookup (−33% to −50% SQL statements per authenticated request).
- Ship per-ABI builds to cut the sideloaded APK by about 25%.
- Downscale receipt photos on the device before upload.

### Interview notes

- Quote **percentages and multipliers**, not absolute milliseconds: the measurements come from a
  development laptop.
- Be ready to explain:
  - why read-modify-write loses updates under PostgreSQL's default `READ COMMITTED` isolation;
  - why the conditional `UPDATE … WHERE balance + :delta >= 0` is atomic, and why updating
    wallets in ascending id order prevents deadlocks;
  - why `(user_id, transaction_date DESC)` serves both `WHERE user_id = ?` and
    `ORDER BY transaction_date DESC LIMIT n`;
  - why aggregating in SQL is faster than loading entities: far fewer rows transferred, and no
    Hibernate hydration or persistence-context overhead.
