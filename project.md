# Mini Project
## End-to-End JDBC Application with Transaction Management & Performance Evaluation (Apache Derby)

---

## Objective

Design, implement, and benchmark a complete JDBC-based database application using Apache Derby that demonstrates explicit transaction management, robust error handling, and empirical performance analysis of different JDBC access patterns.

---

## Problem Statement

Develop a console-driven **Library Loan Management System** that supports concurrent-like operations (simulated sequentially), enforces business rules through ACID transactions, and includes a built-in performance evaluation module. The application must measure and compare execution characteristics of multiple JDBC strategies, then produce a structured performance report.

---

## System Architecture & Components

| Component | Responsibility |
|---|---|
| `ConnectionManager` | Derby DB initialization, connection lifecycle, cleanup |
| `TransactionService` | Explicit transaction boundaries, commit/rollback/savepoint logic |
| `BusinessLogic` | Loan processing, member registration, catalog updates |
| `PerformanceEvaluator` | Benchmark runners, timing utilities, report generator |
| `MainApp` | CLI interface, workflow orchestration, user prompts |

---

## Implementation Steps

### Phase 1: Database Initialization & Schema Design

1. Configure an embedded Derby database using the standard JDBC URL format.
2. Create three normalized tables: `Members`, `Books`, `Loans` with appropriate primary keys, foreign keys, and constraints.
3. Define indexes on frequently queried/searched columns (e.g., `Books.ISBN`, `Loans.MemberID`, `Loans.ReturnDate`).
4. Populate tables with baseline seed data using a setup script or initialization routine.

---

### Phase 2: Transaction Management Implementation

1. Disable auto-commit on all data-modifying operations to enable explicit transaction control.
2. Implement a multi-step business operation (e.g., `processLoan(bookId, memberId)`) that:
   - Verifies book availability
   - Updates book status
   - Inserts a loan record
   - Updates member active loan count
3. Wrap the operation in a `try-catch` block that commits on success and rolls back on any `SQLException`.
4. Add savepoint support to allow partial rollback (e.g., rollback loan insertion if member status update fails).
5. Demonstrate transaction isolation by simulating constraint violations and verifying data consistency post-rollback.

---

### Phase 3: Core Application Workflow

1. Build a menu-driven CLI that allows users to:
   - Register members & add books
   - Process loans & returns
   - Query active loans by member or overdue books
   - Trigger performance benchmarks
2. Ensure all database interactions use `PreparedStatement` for parameterized queries.
3. Implement proper resource cleanup using try-with-resources for `Connection`, `Statement`, and `ResultSet`.

---

### Phase 4: Performance Evaluation Framework

1. Design a benchmarking utility that measures wall-clock execution time using high-resolution timers.
2. Implement the following comparative test suites (run each 3–5 times and average results):
   - **Insert Strategy:** Individual `executeUpdate()` vs. `addBatch()` + `executeBatch()` (1,000 vs 10,000 records)
   - **Query Strategy:** Full-table scan vs. indexed lookup on `Loans` table
   - **Statement Type:** `Statement` (string concatenation) vs. `PreparedStatement` (compilation + execution overhead)
   - **Transaction Granularity:** Per-operation commit vs. batched commit for 100 operations
3. Include a warm-up phase for each test to stabilize JVM JIT compilation and Derby buffer cache.
4. Generate a structured report (console table or CSV) showing:
   - Operation type
   - Record count / query complexity
   - Average execution time (ms)
   - Throughput (ops/sec)
   - Observations & anomalies

---

### Phase 5: Documentation, Cleanup & Validation

1. Write a concise analysis document explaining:
   - How transaction boundaries preserve data integrity during failure scenarios
   - Why certain JDBC patterns outperform others based on Derby's architecture
   - Trade-offs between safety (transactions, prepared statements) and raw speed
2. Implement graceful shutdown logic that closes all resources and optionally drops the embedded database.
3. Validate correctness by running edge cases: duplicate inserts, constraint violations, network/disconnect simulation (if using network mode), and concurrent-like transaction conflicts.

---

## Performance Evaluation Methodology

| Metric | Measurement Approach |
|---|---|
| Execution Time | `System.nanoTime()` before/after operation, convert to ms |
| Statistical Validity | 3–5 runs per test, discard outliers, report mean ± standard deviation |
| JVM/Derby Stability | 100ms warm-up loops, explicit `System.gc()` before benchmark (optional) |
| Derby Internals (Optional) | Enable `SYSCS_UTIL.SYSCS_SET_RUNTIMESTATISTICS(1)` to log scan/join costs |

---

## Expected Deliverables

1. Complete Java source code organized by layer (connection, transaction, business, benchmark, UI)
2. Derby database initialization script or self-bootstrapping setup routine
3. Performance report (markdown, CSV, or console output) with comparative metrics
4. `README.md` with build/run instructions, dependency list, and sample CLI session
5. Short analysis document (1–2 pages) covering transaction behavior and performance findings

---

## Grading Rubric

| Criteria | Weight | Expectations |
|---|---|---|
| Functionality & Correctness | 25% | All features work, schema matches requirements, CRUD operations accurate |
| Transaction Management | 25% | Explicit commits/rollbacks, savepoints used correctly, ACID demonstrated |
| Performance Evaluation | 20% | Valid methodology, multiple test cases, averaged results, clear reporting |
| Code Quality & Architecture | 15% | Proper separation of concerns, exception handling, resource cleanup, prepared statements |
| Documentation & Analysis | 15% | Clear README, meaningful performance insights, transaction behavior explanation |

---

## Derby-Specific Implementation Tips

- Use `jdbc:derby:lab10db;create=true` for embedded mode; append `;shutdown=true` on exit to cleanly release file locks.
- Derby caches pages in memory; explicitly warm up before timing to avoid cold-start penalties.
- Use `DatabaseMetaData` to verify index creation and constraint enforcement programmatically.
- Enable runtime statistics via `CALL SYSCS_UTIL.SYSCS_SET_RUNTIMESTATISTICS(1)` to inspect scan types and join strategies in `derby.log`.
- For network mode testing, switch URL to `jdbc:derby://localhost:1527/lab10db` and start `NetworkServerControl` separately.
