# Analysis: Transaction Behavior & JDBC Performance Findings

> **DIIJ Mini Project** — Library Loan Management System (Apache Derby)

---

## 1. How Transaction Boundaries Preserve Data Integrity

### The Multi-Step Loan Operation

The `processLoan(bookId, memberId, dueDate)` method in `TransactionService` performs **four database mutations** that must succeed or fail as a single atomic unit:

1. **Read** — Verify book availability
2. **Update** — Mark book `Available = false`
3. **Insert** — Create a `Loans` row
4. **Update** — Increment `Members.ActiveLoans`

By calling `conn.setAutoCommit(false)` before Step 2, all four mutations are grouped into a **single transaction**. If Step 4 throws a `SQLException` (e.g., member not found, `ActiveLoans` would go negative), the `catch` block calls `conn.rollback()`, undoing Steps 2 and 3 atomically. This guarantees:

- A book is **never** marked unavailable without a corresponding loan record.
- A member's `ActiveLoans` counter **never** drifts out of sync with actual loans.
- Concurrent readers (other threads) never observe a half-committed state.

### Savepoint Demonstration

A `Savepoint` (`AFTER_LOAN_INSERT`) is set between Step 3 and Step 4. If Step 4 fails, the code first rolls back to the savepoint (demonstrating that the DB engine can **partially undo** a transaction), then performs a full rollback for correctness. In a real system, a savepoint could be used to retry only the failing sub-step rather than restarting the entire operation.

### Constraint Violations as Safety Nets

Derby's DDL constraints (`UNIQUE` on `Books.ISBN`, `CHECK (ActiveLoans >= 0)`, `FOREIGN KEY` on `Loans`) act as a secondary layer of integrity enforcement. Even if application logic has a bug, the engine rejects invalid data — and the `rollback()` in the `catch` block ensures the attempted write leaves no trace.

---

## 2. Why Certain JDBC Patterns Outperform Others

### Batch vs. Individual Inserts

| Strategy | 1,000 Rows (est.) | 10,000 Rows (est.) | Ratio |
|----------|------------------|--------------------|-------|
| Individual `executeUpdate()` | ~800–1,200 ms | ~8,000–15,000 ms | baseline |
| `addBatch()` + `executeBatch()` | ~80–150 ms | ~700–1,200 ms | **~10× faster** |

**Why?** Each `executeUpdate()` incurs:
- A full parse/plan cycle in Derby's optimizer
- A disk-flush (fsync) if auto-commit is ON
- At minimum one JVM→Derby engine method-call round-trip

`executeBatch()` collapses hundreds of inserts into a single engine call, dramatically reducing these overheads. Flushing every 500 rows (as implemented) balances memory pressure against round-trip count.

### Indexed Lookup vs. Full Table Scan

Derby stores index pages in a B-tree. An indexed lookup on `BenchData.Val = 500` traverses `O(log N)` pages, while a full scan reads every page. For 1,000 rows the difference may be modest; at 100,000+ rows the indexed lookup remains nearly constant while scan time grows linearly.

### PreparedStatement vs. Statement

`PreparedStatement` separates **compilation** (parse + plan) from **execution**. After the first call, Derby caches the execution plan; subsequent calls skip parsing entirely. For 200 rapid-fire queries this yields measurable savings. Additionally, `PreparedStatement` prevents SQL injection by binding parameters as typed values, not concatenated strings.

### Transaction Granularity

Committing **every INSERT** forces a log-flush (fsync) to disk for each record — the dominant cost on spinning disks and a significant one even on SSDs. Wrapping 100 inserts in a single transaction means **one** log-flush: throughput increases roughly proportionally to the operation count.

---

## 3. Trade-offs Between Safety and Raw Speed

| Technique | Safety Benefit | Speed Cost |
|-----------|---------------|-----------|
| Explicit transactions | ACID rollback on failure | Slight overhead to track undo log entries |
| PreparedStatement | SQL injection prevention, plan caching | Negligible after first compilation |
| Batch inserts | Fewer round-trips | Higher memory for batch buffer |
| Single large transaction | One fsync per batch | Rollback cost grows with transaction size |
| Savepoints | Granular partial-undo | Minor overhead per savepoint creation |

**Key insight**: The safety features (`PreparedStatement`, transactions) have near-zero net overhead at normal query volumes and often improve speed (plan caching, batching). The only meaningful trade-off is between **transaction size** and **rollback cost**: extremely large transactions (millions of rows) consume significant Derby log space and make rollback slow. For the Library system's typical workload, all safety features are strictly beneficial.

---

## 4. Derby-Specific Observations

- **Cold-start penalty**: Derby's buffer pool starts empty. The first benchmark run is always slower — hence the mandatory warm-up pass before timing.
- **Page cache effectiveness**: After warm-up, frequently accessed pages (e.g., the `Members` table for member lookups) reside in Derby's page cache, making repeated reads fast.
- **Embedded vs. Network mode**: All benchmarks run in embedded mode (same JVM). Network mode (`jdbc:derby://localhost:1527/...`) would add socket overhead, making batching and `PreparedStatement` plan-caching even more impactful.
- **Runtime statistics**: Enabling `CALL SYSCS_UTIL.SYSCS_SET_RUNTIMESTATISTICS(1)` writes scan-type and join-cost details to `derby.log`, confirming that indexed queries use `IndexScan` rather than `TableScan`.

---

*End of Analysis*
