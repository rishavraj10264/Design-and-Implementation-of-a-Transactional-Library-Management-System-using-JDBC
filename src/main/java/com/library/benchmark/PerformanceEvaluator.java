package com.library.benchmark;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Logger;

import com.library.connection.ConnectionManager;

/**
 * Comprehensive JDBC Performance Evaluation Framework.
 *
 * Runs comparative benchmarks across:
 *   - Insert strategy: individual vs. batch
 *   - Query strategy: full-table scan vs. indexed lookup
 *   - Statement type: Statement vs. PreparedStatement
 *   - Transaction granularity: per-operation commit vs. batched commit
 *
 * Each test runs 5 times (with 1 warm-up iteration) and reports
 * mean ± standard deviation, plus throughput (ops/sec).
 */
public class PerformanceEvaluator {

    private static final Logger LOGGER = Logger.getLogger(PerformanceEvaluator.class.getName());

    private static final int RUNS       = 5;
    private static final int WARMUP     = 1;
    private static final int SMALL_N    = 1_000;
    private static final int LARGE_N    = 10_000;

    private final ConnectionManager cm;
    private final List<BenchmarkResult> results = new ArrayList<>();

    public PerformanceEvaluator(ConnectionManager cm) {
        this.cm = cm;
    }

    // ==================================================================
    // Public Entry Point
    // ==================================================================

    /**
     * Executes all benchmark suites and prints a formatted report to stdout.
     */
    public void runAllBenchmarks() throws SQLException {
        System.out.println("\n" + banner("PERFORMANCE EVALUATION — Library Loan Management System"));

        ensureBenchmarkTable();

        runInsertBenchmarks();
        runQueryBenchmarks();
        runStatementTypeBenchmarks();
        runTransactionGranularityBenchmarks();

        printReport();

        cleanupBenchmarkTable();
    }

    // ==================================================================
    // Suite 1: Insert Strategy (Individual vs. Batch)
    // ==================================================================

    private void runInsertBenchmarks() throws SQLException {
        System.out.println("\n[1/4] Insert Strategy Benchmarks...");

        for (int n : new int[]{SMALL_N, LARGE_N}) {
            double[] indTimes = measure(() -> individualInserts(n), n, WARMUP, RUNS, "individual");
            results.add(new BenchmarkResult(
                "Individual INSERT", n, mean(indTimes), stdDev(indTimes), throughput(n, mean(indTimes)),
                "No batching; one round-trip per record"
            ));

            double[] batTimes = measure(() -> batchInserts(n), n, WARMUP, RUNS, "batch");
            results.add(new BenchmarkResult(
                "Batch INSERT (addBatch)", n, mean(batTimes), stdDev(batTimes), throughput(n, mean(batTimes)),
                "Single round-trip; dramatically fewer network/lock cycles"
            ));
        }
    }

    private void individualInserts(int n) throws SQLException {
        Connection conn = cm.getConnection();
        conn.setAutoCommit(false);
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO BenchData(Val, Tag) VALUES (?, ?)")) {
            for (int i = 0; i < n; i++) {
                ps.setInt(1, i);
                ps.setString(2, "row_" + i);
                ps.executeUpdate();
            }
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(true);
            truncateBenchData();
        }
    }

    private void batchInserts(int n) throws SQLException {
        Connection conn = cm.getConnection();
        conn.setAutoCommit(false);
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO BenchData(Val, Tag) VALUES (?, ?)")) {
            for (int i = 0; i < n; i++) {
                ps.setInt(1, i);
                ps.setString(2, "row_" + i);
                ps.addBatch();
                if ((i + 1) % 500 == 0) ps.executeBatch(); // flush every 500
            }
            ps.executeBatch();
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(true);
            truncateBenchData();
        }
    }

    // ==================================================================
    // Suite 2: Query Strategy (Full Scan vs. Indexed Lookup)
    // ==================================================================

    private void runQueryBenchmarks() throws SQLException {
        System.out.println("[2/4] Query Strategy Benchmarks...");

        // Populate data for querying
        populateBenchData(SMALL_N);

        double[] scanTimes = measure(this::fullTableScan, SMALL_N, WARMUP, RUNS, "full-scan");
        results.add(new BenchmarkResult(
            "Full Table Scan", SMALL_N, mean(scanTimes), stdDev(scanTimes), throughput(SMALL_N, mean(scanTimes)),
            "Reads every row; cost proportional to table size"
        ));

        double[] idxTimes = measure(this::indexedLookup, 1, WARMUP, RUNS, "indexed");
        results.add(new BenchmarkResult(
            "Indexed Lookup (Val=500)", 1, mean(idxTimes), stdDev(idxTimes), throughput(1, mean(idxTimes)),
            "Uses BenchData index; O(log n) seek"
        ));

        truncateBenchData();
    }

    private void fullTableScan() throws SQLException {
        String sql = "SELECT * FROM BenchData";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) { rs.getInt("Val"); }
        }
    }

    private void indexedLookup() throws SQLException {
        String sql = "SELECT * FROM BenchData WHERE Val = ?";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, 500);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) { rs.getInt("Val"); }
            }
        }
    }

    // ==================================================================
    // Suite 3: Statement vs. PreparedStatement
    // ==================================================================

    private void runStatementTypeBenchmarks() throws SQLException {
        System.out.println("[3/4] Statement Type Benchmarks...");

        int reps = 200;

        double[] stmtTimes = measure(() -> rawStatementQueries(reps), reps, WARMUP, RUNS, "Statement");
        results.add(new BenchmarkResult(
            "java.sql.Statement (string concat)", reps, mean(stmtTimes), stdDev(stmtTimes),
            throughput(reps, mean(stmtTimes)),
            "Re-parsed every execution; also vulnerable to SQL injection"
        ));

        double[] psTimes = measure(() -> preparedStatementQueries(reps), reps, WARMUP, RUNS, "PreparedStatement");
        results.add(new BenchmarkResult(
            "PreparedStatement (compiled)", reps, mean(psTimes), stdDev(psTimes),
            throughput(reps, mean(psTimes)),
            "Plan cached after first compilation; repeated executions faster"
        ));
    }

    @SuppressWarnings("SqlInjection")
    private void rawStatementQueries(int reps) throws SQLException {
        try (Connection conn = cm.getConnection();
             Statement stmt = conn.createStatement()) {
            for (int i = 0; i < reps; i++) {
                int val = i % 10;
                try (ResultSet rs = stmt.executeQuery(
                        "SELECT * FROM Members WHERE MemberID = " + val)) {
                    while (rs.next()) { rs.getString("Name"); }
                }
            }
        }
    }

    private void preparedStatementQueries(int reps) throws SQLException {
        String sql = "SELECT * FROM Members WHERE MemberID = ?";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < reps; i++) {
                ps.setInt(1, i % 10);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) { rs.getString("Name"); }
                }
            }
        }
    }

    // ==================================================================
    // Suite 4: Transaction Granularity
    // ==================================================================

    private void runTransactionGranularityBenchmarks() throws SQLException {
        System.out.println("[4/4] Transaction Granularity Benchmarks...");

        int ops = 100;

        double[] perOpTimes = measure(() -> perOperationCommit(ops), ops, WARMUP, RUNS, "per-op");
        results.add(new BenchmarkResult(
            "Per-operation COMMIT (100 ops)", ops, mean(perOpTimes), stdDev(perOpTimes),
            throughput(ops, mean(perOpTimes)),
            "Each INSERT commits separately; high durability, high overhead"
        ));

        double[] batchedTimes = measure(() -> batchedCommit(ops), ops, WARMUP, RUNS, "batched");
        results.add(new BenchmarkResult(
            "Batched COMMIT (100 ops, 1 tx)", ops, mean(batchedTimes), stdDev(batchedTimes),
            throughput(ops, mean(batchedTimes)),
            "All ops in one transaction; one fsync; much faster"
        ));
    }

    private void perOperationCommit(int ops) throws SQLException {
        for (int i = 0; i < ops; i++) {
            Connection conn = cm.getConnection();
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO BenchData(Val, Tag) VALUES (?, ?)")) {
                ps.setInt(1, i);
                ps.setString(2, "txrow_" + i);
                ps.executeUpdate();
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
        truncateBenchData();
    }

    private void batchedCommit(int ops) throws SQLException {
        Connection conn = cm.getConnection();
        conn.setAutoCommit(false);
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO BenchData(Val, Tag) VALUES (?, ?)")) {
            for (int i = 0; i < ops; i++) {
                ps.setInt(1, i);
                ps.setString(2, "brow_" + i);
                ps.addBatch();
            }
            ps.executeBatch();
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(true);
            truncateBenchData();
        }
    }

    // ==================================================================
    // Benchmark Infrastructure
    // ==================================================================

    @FunctionalInterface
    interface BenchmarkTask { void run() throws SQLException; }

    private double[] measure(BenchmarkTask task, int opCount, int warmup, int runs, String label) throws SQLException {
        // Warm-up
        for (int i = 0; i < warmup; i++) {
            try { task.run(); } catch (Exception ignored) {}
        }
        System.gc(); // Optional JVM nudge before timing

        double[] times = new double[runs];
        for (int r = 0; r < runs; r++) {
            long start = System.nanoTime();
            task.run();
            times[r] = (System.nanoTime() - start) / 1_000_000.0; // → ms
            System.out.printf("    [%s] run %d: %.2f ms%n", label, r + 1, times[r]);
        }
        return times;
    }

    private double mean(double[] a) {
        double sum = 0; for (double v : a) sum += v; return sum / a.length;
    }

    private double stdDev(double[] a) {
        double m = mean(a), variance = 0;
        for (double v : a) variance += (v - m) * (v - m);
        return Math.sqrt(variance / a.length);
    }

    private double throughput(int ops, double meanMs) {
        if (meanMs <= 0) return 0;
        return ops / (meanMs / 1000.0);
    }

    // ==================================================================
    // Report
    // ==================================================================

    private void printReport() {
        System.out.println("\n" + banner("PERFORMANCE REPORT"));
        System.out.printf("  %-42s  %-10s  %-10s  %-10s  %-14s  %s%n",
                "Operation", "Records", "Mean(ms)", "StdDev", "Ops/sec", "Observation");
        System.out.println("  " + "-".repeat(130));
        for (BenchmarkResult r : results) {
            System.out.printf("  %-42s  %-10d  %-10.2f  %-10.2f  %-14.1f  %s%n",
                    r.name, r.records, r.meanMs, r.stdDevMs, r.opsPerSec, r.observation);
        }
        System.out.println("  " + "-".repeat(130));
        System.out.println("\n  Results saved in-memory. See analysis.md for interpretation.\n");
    }

    // ==================================================================
    // Benchmark Table Helpers
    // ==================================================================

    private void ensureBenchmarkTable() throws SQLException {
        try (Connection conn = cm.getConnection();
             Statement stmt = conn.createStatement()) {
            try {
                stmt.executeUpdate("CREATE TABLE BenchData (Val INT, Tag VARCHAR(50))");
                stmt.executeUpdate("CREATE INDEX idx_bench_val ON BenchData(Val)");
            } catch (SQLException e) {
                if (!"X0Y32".equals(e.getSQLState())) throw e; // X0Y32 = table already exists
                // Table exists, ensure it's empty
                truncateBenchData();
            }
        }
    }

    private void populateBenchData(int n) throws SQLException {
        Connection conn = cm.getConnection();
        conn.setAutoCommit(false);
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO BenchData(Val, Tag) VALUES (?, ?)")) {
            for (int i = 0; i < n; i++) {
                ps.setInt(1, i);
                ps.setString(2, "seed_" + i);
                ps.addBatch();
                if ((i + 1) % 500 == 0) ps.executeBatch();
            }
            ps.executeBatch();
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(true);
        }
    }

    private void truncateBenchData() throws SQLException {
        try (Connection conn = cm.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DELETE FROM BenchData");
        }
    }

    private void cleanupBenchmarkTable() {
        try (Connection conn = cm.getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP TABLE BenchData");
        } catch (SQLException ignored) {}
    }

    private String banner(String title) {
        String line = "=".repeat(110);
        return "\n  " + line + "\n  " + title + "\n  " + line;
    }

    // ==================================================================
    // Result Record
    // ==================================================================

    static class BenchmarkResult {
        String name, observation;
        int records;
        double meanMs, stdDevMs, opsPerSec;

        BenchmarkResult(String name, int records, double meanMs, double stdDevMs, double opsPerSec, String obs) {
            this.name = name; this.records = records; this.meanMs = meanMs;
            this.stdDevMs = stdDevMs; this.opsPerSec = opsPerSec; this.observation = obs;
        }
    }
}
