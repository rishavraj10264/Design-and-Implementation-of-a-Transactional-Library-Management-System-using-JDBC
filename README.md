# Library Loan Management System

> **DIIJ Mini Project** — End-to-End JDBC Application with Transaction Management & Performance Evaluation using Apache Derby

---

## Table of Contents

1. [Project Overview](#1-project-overview)
2. [System Architecture](#2-system-architecture)
3. [Database Schema](#3-database-schema)
4. [Features](#4-features)
5. [Transaction Management](#5-transaction-management)
6. [Performance Benchmarks](#6-performance-benchmarks)
7. [Prerequisites & Setup Guide](#7-prerequisites--setup-guide)
8. [Build & Run](#8-build--run)
9. [CLI Walkthrough](#9-cli-walkthrough)
10. [Project Structure](#10-project-structure)
11. [Configuration & Derby Notes](#11-configuration--derby-notes)
12. [Dependencies](#12-dependencies)

---

## 1. Project Overview

This is a fully-functional, console-driven **Library Loan Management System** built as a demonstration of enterprise-grade JDBC practices. The system manages library members, book catalogs, and loan records through a menu-driven CLI, while simultaneously serving as an educational benchmark for comparing different JDBC access strategies.

### What It Demonstrates

| JDBC Concept | How It's Applied |
|---|---|
| Explicit transaction control | Multi-step loan processing with manual commit/rollback |
| Savepoints | Partial rollback within a transaction if a sub-step fails |
| Prepared statements | Every user-facing query uses `?` parameters — zero string concatenation |
| Batch inserts | Benchmark compares `executeUpdate()` vs `addBatch()` for 1K–10K rows |
| Indexed queries | Schema includes 4 indexes; benchmark compares full scan vs. index lookup |
| Resource management | All `Connection`, `Statement`, and `ResultSet` objects use try-with-resources |
| ACID properties | Atomicity and consistency verified by demonstrating constraint violations and rollbacks |

### Technology Stack

| Component | Technology |
|---|---|
| Language | Java 17+ |
| Database | Apache Derby 10.16.1.1 (Embedded Mode) |
| Build Tool | Maven 3.9 (bundled — no install required) |
| JDBC Driver | `org.apache.derby.jdbc.EmbeddedDriver` |

---

## 2. System Architecture

The codebase is organized into **five layers**, each with a single, well-defined responsibility:

```
┌─────────────────────────────────────────────────────┐
│                     MainApp (UI)                     │
│       Menu-driven CLI, workflow orchestration        │
├──────────────────────┬──────────────────────────────┤
│   BusinessLogic      │    TransactionService         │
│   CRUD operations    │    Commit / Rollback /         │
│   (PreparedStmt)     │    Savepoint management        │
├──────────────────────┴──────────────────────────────┤
│              PerformanceEvaluator                    │
│   4 benchmark suites, timing, report generation      │
├─────────────────────────────────────────────────────┤
│              ConnectionManager                       │
│   DB init, schema creation, seed data, shutdown      │
└─────────────────────────────────────────────────────┘
                         │
                 Apache Derby (Embedded)
                    librarydb/ (files)
```

### Component Responsibilities

| Class | Package | Role |
|---|---|---|
| `ConnectionManager` | `connection` | Loads Derby driver, creates schema & indexes, inserts seed data, handles graceful shutdown |
| `TransactionService` | `transaction` | Disables auto-commit, manages `commit()`, `rollback()`, and `setSavepoint()` for all multi-step operations |
| `BusinessLogic` | `business` | Implements all read/write operations using `PreparedStatement` and try-with-resources |
| `PerformanceEvaluator` | `benchmark` | Runs 4 timed benchmark suites with warm-up passes; generates a structured console/CSV-style report |
| `MainApp` | `ui` | Presents the interactive menu, reads user input, and delegates to the correct service layer |

---

## 3. Database Schema

The system uses three normalized relational tables with constraints, foreign keys, and performance indexes.

### Entity Relationship

```
Members ──────< Loans >────── Books
  (1)           (many)         (1)
```

### Table Definitions

```sql
-- Members: library cardholders
CREATE TABLE Members (
    MemberID    INT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    Name        VARCHAR(100) NOT NULL,
    Email       VARCHAR(150) NOT NULL UNIQUE,
    Phone       VARCHAR(20),
    JoinDate    DATE DEFAULT CURRENT_DATE,
    ActiveLoans INT DEFAULT 0 CHECK (ActiveLoans >= 0)
);

-- Books: library catalog
CREATE TABLE Books (
    BookID      INT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    ISBN        VARCHAR(20)  NOT NULL UNIQUE,
    Title       VARCHAR(200) NOT NULL,
    Author      VARCHAR(100) NOT NULL,
    Genre       VARCHAR(50),
    Available   BOOLEAN DEFAULT TRUE
);

-- Loans: borrow records linking Members and Books
CREATE TABLE Loans (
    LoanID      INT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    MemberID    INT  NOT NULL REFERENCES Members(MemberID),
    BookID      INT  NOT NULL REFERENCES Books(BookID),
    LoanDate    DATE DEFAULT CURRENT_DATE,
    DueDate     DATE NOT NULL,
    ReturnDate  DATE,
    Status      VARCHAR(20) DEFAULT 'ACTIVE'
                CHECK (Status IN ('ACTIVE', 'RETURNED', 'OVERDUE'))
);

-- Performance indexes
CREATE INDEX idx_books_isbn       ON Books(ISBN);
CREATE INDEX idx_loans_memberid   ON Loans(MemberID);
CREATE INDEX idx_loans_returndate ON Loans(ReturnDate);
CREATE INDEX idx_loans_status     ON Loans(Status);
```

### Seed Data (Pre-loaded on First Run)

- **5 members** — Alice Johnson, Bob Smith, Carol White, David Brown, Eva Martinez
- **10 books** — Classic and dystopian fiction (Orwell, Tolkien, Fitzgerald, etc.)

---

## 4. Features

### Member Management
- Register new members with name, email, and phone
- List all members with their current active loan count

### Book Catalog
- Add new books with ISBN, title, author, and genre
- List all books showing availability status
- Search for a specific book by ISBN (uses indexed lookup)

### Loan Operations
- **Process a Loan** — wraps a 4-step business operation in a single ACID transaction:
  1. Verify the book is available
  2. Mark the book as unavailable
  3. Insert a `Loans` record
  4. Increment the member's `ActiveLoans` counter
- **Return a Book** — reverses the loan in a single transaction (updates loan status, restores book availability, decrements counter)
- **View all Loans** — joined query across all three tables

### Query & Reports
- Active loans filtered by a specific member
- Overdue books (loans where `DueDate < CURRENT_DATE` and status is `ACTIVE`)

### Transaction Demonstrations
- **Rollback demo** — attempts to insert a duplicate ISBN; catches `SQLException` and demonstrates that the database remains consistent after rollback
- **Savepoint demo** — inserts a book (Step 1), sets a savepoint, then deliberately triggers a `CHECK` constraint violation (Step 2), rolls back to the savepoint, and confirms partial state handling

---

## 5. Transaction Management

The core business operation `processLoan()` in `TransactionService` demonstrates all key JDBC transaction concepts in sequence:

```
conn.setAutoCommit(false)
        │
        ▼
  [Step 1] Verify book availability         ← read-only check
        │
        ▼
  [Step 2] UPDATE Books SET Available=false  ← first mutation
        │
        ▼
  [Step 3] INSERT INTO Loans (...)           ← second mutation
        │
   setSavepoint("AFTER_LOAN_INSERT")        ← savepoint here
        │
        ▼
  [Step 4] UPDATE Members SET ActiveLoans+1  ← third mutation
        │
   ┌────┴────┐
SUCCESS    FAILURE
   │          │
commit()   rollback(savepoint) → rollback()
```

**Why this matters:**
- If Step 4 fails (e.g., member doesn't exist), the database is fully restored — no orphaned loan records, no book stuck as unavailable.
- The savepoint between Step 3 and Step 4 demonstrates that Derby supports partial transaction undo; in a real system this could allow retry logic before the full rollback.

---

## 6. Performance Benchmarks

Accessible via **Menu Option 6**, the benchmark module runs four comparison suites.

### Suite 1 — Insert Strategy

Compares inserting **1,000** and **10,000** records using two strategies:

| Strategy | Approach | Expected Outcome |
|---|---|---|
| Individual `executeUpdate()` | One round-trip + one fsync per record | Slow; linear overhead |
| `addBatch()` + `executeBatch()` | Batches of 500; one round-trip per batch | ~10× faster |

### Suite 2 — Query Strategy

Compares reading from a 1,000-row table:

| Strategy | Approach | Expected Outcome |
|---|---|---|
| Full Table Scan | `SELECT * FROM BenchData` | Reads every page; O(N) |
| Indexed Lookup | `SELECT * FROM BenchData WHERE Val = ?` | B-tree seek; O(log N) |

### Suite 3 — Statement Type

Executes 200 `SELECT` queries against the `Members` table:

| Strategy | Approach | Expected Outcome |
|---|---|---|
| `java.sql.Statement` | String concatenation, re-parsed every call | Slower; also SQL-injection risk |
| `PreparedStatement` | Plan compiled once, reused 200× | Faster on repeated executions |

### Suite 4 — Transaction Granularity

Inserts 100 records with two commit strategies:

| Strategy | Approach | Expected Outcome |
|---|---|---|
| Per-operation COMMIT | 100 separate transactions, 100 fsyncs | Slow; high durability overhead |
| Batched COMMIT | 1 transaction wrapping all 100 inserts, 1 fsync | ~100× faster write throughput |

### Benchmark Methodology

- **Warm-up**: 1 full iteration before timing begins (stabilizes JVM JIT and Derby buffer cache)
- **Runs**: 5 timed iterations per strategy
- **Timing**: `System.nanoTime()` converted to milliseconds
- **Reporting**: Mean time (ms), standard deviation, and throughput (ops/sec)

---

## 7. Prerequisites & Setup Guide

### Step 1 — Verify Java Installation

The project requires **Java 17 or higher**. Check your version:

```powershell
java -version
```

Expected output (version number must be ≥ 17):

```
java version "17.0.x" ...
# or
java version "21.0.x" ...
# or any version 17+
```

**If Java is not installed:**

1. Download the JDK from [https://adoptium.net](https://adoptium.net) (Temurin is recommended) or [https://www.oracle.com/java/technologies/downloads/](https://www.oracle.com/java/technologies/downloads/)
2. Run the installer and follow the prompts
3. Verify with `java -version` in a new terminal window

> **Note:** This project was tested with Java 24 — it is fully compatible with any version ≥ 17.

---

### Step 2 — Clone or Download the Project

If using Git:

```powershell
git clone <your-repo-url>
cd DIIJ_MINI_PROJECT
```

Or simply navigate to the project folder if you already have it:

```powershell
cd C:\DIIJ_MINI_PROJECT
```

---

### Step 3 — Maven (Already Bundled — No Install Needed)

Maven is **pre-bundled** in the `maven/` directory. You do **not** need to install Maven separately.

The `build.bat` helper script automatically uses this bundled Maven. If you prefer to use a system-wide Maven installation, ensure `mvn` is on your PATH and skip to Step 4.

To verify the bundled Maven works:

```powershell
.\maven\apache-maven-3.9.6\bin\mvn.cmd --version
```

Expected output:

```
Apache Maven 3.9.6
Maven home: C:\DIIJ_MINI_PROJECT\maven\apache-maven-3.9.6
Java version: 24.0.x, ...
```

---

### Step 4 — Build the Project

**Option A — Using `build.bat` (Recommended)**

```powershell
.\build.bat build
```

**Option B — Using the bundled Maven directly**

```powershell
.\maven\apache-maven-3.9.6\bin\mvn.cmd clean package -f pom.xml
```

**Option C — Using system Maven (if installed)**

```powershell
mvn clean package
```

On the **first build**, Maven downloads Apache Derby from Maven Central (~4 MB). This requires an internet connection once. Subsequent builds use the local cache and work offline.

A successful build ends with:

```
[INFO] BUILD SUCCESS
[INFO] ------------------------------------------------------------------------
[INFO] Total time: ~15-25 s
```

The fat JAR is created at:

```
target/library-loan-system.jar
```

> This JAR bundles Derby and all dependencies — it is fully self-contained and runs anywhere Java 17+ is installed.

---

### Step 5 — Run the Application

**Option A — Using `build.bat` (builds + runs in one step)**

```powershell
.\build.bat
```

**Option B — Run the pre-built JAR directly**

```powershell
java -jar target\library-loan-system.jar
```

**Option C — Build and run in one step with `build.bat run`**

```powershell
.\build.bat run
```

On the **very first run**, the application automatically:
1. Creates the embedded Derby database (`librarydb/` folder)
2. Executes all DDL (tables + indexes)
3. Inserts the seed data (5 members, 10 books)
4. Opens the main menu

On **subsequent runs**, it detects the existing database and skips initialization.

---

### Step 6 — Reset the Database (Optional)

To wipe all data and start fresh:

```powershell
.\build.bat reset-db
```

This deletes the `librarydb/` directory. The next run will recreate schema and seed data automatically.

---

### `build.bat` Command Reference

| Command | Action |
|---|---|
| `.\build.bat` | Build + run (default) |
| `.\build.bat build` | Compile and package only |
| `.\build.bat run` | Run existing JAR (builds first if JAR missing) |
| `.\build.bat clean` | Delete `target/` directory |
| `.\build.bat reset-db` | Delete `librarydb/` to reset all data |

---

## 8. Build & Run

### Quick Reference

```powershell
# Build
.\maven\apache-maven-3.9.6\bin\mvn.cmd clean package -f pom.xml

# Run
java -jar target\library-loan-system.jar

# Or both in one command
.\build.bat
```

### Troubleshooting

| Symptom | Likely Cause | Fix |
|---|---|---|
| `java: command not found` | Java not installed or not on PATH | Install JDK 17+; restart terminal |
| `BUILD FAILURE` during compile | Java < 17 | Upgrade JDK |
| `BUILD FAILURE` downloading deps | No internet connection on first build | Connect to internet for first build; subsequent builds are offline |
| App crashes on startup | Corrupt `librarydb/` from a previous bad run | Run `.\build.bat reset-db` |
| `08006` in logs on exit | Derby single-database shutdown signal | **Normal** — not an error |
| `XJ015` in logs on exit | Derby engine shutdown signal | **Normal** — not an error |

---

## 9. CLI Walkthrough

```
  +======================================================+
  |     JDBC Library Management System w/ Apache Derby  |
  |     DIIJ Mini Project -- JDBC & Transaction Demo     |
  +======================================================+

  Initializing database...
  Database ready.

  +==========================================+
  |   Library Loan Management System         |
  +==========================================+
  |  [1] Member Management                   |
  |  [2] Book Catalog                        |
  |  [3] Loan Operations                     |
  |  [4] Query & Reports                     |
  |  [5] Transaction Demonstrations          |
  |  [6] Run Performance Benchmarks          |
  |  [0] Exit                                |
  +==========================================+
  Select option:
```

### Example: Processing a Loan (Option 3 → 1)

```
  Select option: 3

  -- Loan Operations --
  [1] Process New Loan
  [2] Return Book
  [3] View All Loans

  Select: 1

  (Members table displayed...)
  MemberID: 1

  (Books table displayed...)
  BookID: 3

  Due date will be: 2026-05-25 (14-day loan)
  Press ENTER to accept or enter custom date (YYYY-MM-DD):

  ✓ Loan created. LoanID = 1
```

### Example: Running Benchmarks (Option 6)

```
  Select option: 6

  WARNING: Benchmarks insert thousands of records.
  This may take 1-3 minutes depending on hardware.
  Proceed? (yes/no): yes

  [1/4] Insert Strategy Benchmarks...
    [individual] run 1: 1243.72 ms
    [individual] run 2: 1198.45 ms
    ...
    [batch] run 1: 112.34 ms
    ...

  PERFORMANCE REPORT
  --------------------------------------------------------------------------------------------------
  Operation                           Records    Mean(ms)   StdDev     Ops/sec        Observation
  --------------------------------------------------------------------------------------------------
  Individual INSERT                   1000       1215.23    28.44      822.8          No batching; one round-trip per record
  Batch INSERT (addBatch)             1000       109.87     5.21       9102.7         Single round-trip; dramatically fewer lock cycles
  ...
```

---

## 10. Project Structure

```
C:\DIIJ_MINI_PROJECT\
│
├── pom.xml                          # Maven project descriptor (Derby 10.16.1.1 dep + assembly plugin)
├── build.bat                        # Build/run helper using bundled Maven
├── README.md                        # This file
├── analysis.md                      # 2-page transaction & performance analysis document
├── project.md                       # Original project specification
├── .gitignore                       # Git exclusions (target/, librarydb/, maven/, etc.)
│
├── maven/                           # Bundled Maven 3.9.6 (not committed to git)
│   └── apache-maven-3.9.6/
│
├── target/                          # Build output (not committed to git)
│   └── library-loan-system.jar      # Fat JAR with all dependencies bundled
│
├── librarydb/                       # Derby database files (not committed to git)
│   └── ...                          # Created automatically on first run
│
└── src/main/java/com/library/
    │
    ├── connection/
    │   └── ConnectionManager.java   # Derby lifecycle: init, schema DDL, seed data, shutdown
    │
    ├── transaction/
    │   └── TransactionService.java  # processLoan(), returnBook(), demonstrateRollback(),
    │                                #   demonstrateSavepoint() — all explicit TX management
    │
    ├── business/
    │   └── BusinessLogic.java       # registerMember(), addBook(), listAllLoans(),
    │                                #   listActiveLoansByMember(), listOverdueLoans()
    │
    ├── benchmark/
    │   └── PerformanceEvaluator.java # runAllBenchmarks(), 4 suites, BenchmarkResult records,
    │                                 #   warm-up logic, nanoTime timing, tabular report
    │
    └── ui/
        └── MainApp.java             # main(), menu loop, all sub-menus, input helpers
```

---

## 11. Configuration & Derby Notes

### Derby URL Formats

| Purpose | JDBC URL |
|---|---|
| Create + connect (first run) | `jdbc:derby:librarydb;create=true` |
| Connect only (existing DB) | `jdbc:derby:librarydb` |
| Shutdown | `jdbc:derby:librarydb;shutdown=true` |

### Expected Shutdown Behavior

Derby throws a `SQLException` on shutdown — this is by design, not an error:

| SQL State | Meaning | Severity |
|---|---|---|
| `XJ015` | Full Derby engine shut down | ✅ Normal |
| `08006` | Single database shut down | ✅ Normal |

Both are caught and logged as `INFO` in this application.

### Database Location

The `librarydb/` directory is created in the **current working directory** when the JAR is executed. Run the JAR from the project root to keep it predictable.

### Derby Log

Derby writes its internal log to `derby.log` in the working directory. This file is excluded from Git via `.gitignore`. It is useful for diagnosing query plans by enabling runtime statistics:

```sql
CALL SYSCS_UTIL.SYSCS_SET_RUNTIMESTATISTICS(1);
-- run your query here
-- then inspect derby.log for scan/join cost breakdown
```

---

## 12. Dependencies

| Artifact | Version | License | Purpose |
|---|---|---|---|
| `org.apache.derby:derby` | 10.16.1.1 | Apache 2.0 | Embedded relational database engine |
| `org.apache.derby:derbytools` | 10.16.1.1 | Apache 2.0 | Derby tooling utilities |

No other runtime dependencies. The Maven Assembly Plugin bundles Derby into the fat JAR at build time.

---

## License

This project is submitted as coursework for the DIIJ module. All source code is original.
