package com.library.ui;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Scanner;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.library.benchmark.PerformanceEvaluator;
import com.library.business.BusinessLogic;
import com.library.connection.ConnectionManager;
import com.library.transaction.TransactionService;

/**
 * Main CLI interface for the Library Loan Management System.
 * Orchestrates all workflows through a menu-driven console interface.
 */
public class MainApp {

    private static final Logger LOGGER = Logger.getLogger(MainApp.class.getName());

    private final ConnectionManager cm   = new ConnectionManager();
    private final BusinessLogic     bl;
    private final TransactionService ts;
    private final PerformanceEvaluator pe;
    private final Scanner scanner        = new Scanner(System.in);

    public MainApp() {
        bl  = new BusinessLogic(cm);
        ts  = new TransactionService(cm);
        pe  = new PerformanceEvaluator(cm);
    }

    // ==================================================================
    // Entry Point
    // ==================================================================

    public static void main(String[] args) {
        // Suppress Derby info logging to keep console clean
        System.setProperty("derby.stream.error.field", "com.library.ui.MainApp.DEV_NULL");
        System.setProperty("derby.infolog.append", "false");

        MainApp app = new MainApp();
        try {
            app.run();
        } catch (Exception e) {
            System.err.println("[FATAL] Unhandled exception: " + e.getMessage());
            LOGGER.log(Level.SEVERE, "Fatal error", e);
        } finally {
            app.cm.shutdown();
        }
    }

    /** Derby null log field — keeps output clean */
    public static final java.io.OutputStream DEV_NULL = new java.io.OutputStream() {
        @Override public void write(int b) {}
        @Override public void write(byte[] b, int off, int len) {}
    };

    // ==================================================================
    // Application Loop
    // ==================================================================

    private void run() throws SQLException {
        System.out.println(banner());
        System.out.println("  Initializing database...");
        cm.init();
        System.out.println("  Database ready.\n");

        boolean running = true;
        while (running) {
            printMainMenu();
            int choice = readInt("  Select option: ");

            switch (choice) {
                case 1  -> memberMenu();
                case 2  -> bookMenu();
                case 3  -> loanMenu();
                case 4  -> queryMenu();
                case 5  -> transactionDemoMenu();
                case 6  -> runBenchmarks();
                case 0  -> running = false;
                default -> System.out.println("  Invalid option. Try again.");
            }
        }

        System.out.println("\n  Shutting down... Goodbye!\n");
    }

    // ==================================================================
    // Sub-menus
    // ==================================================================

    private void memberMenu() throws SQLException {
        System.out.println("\n  ── Member Management ──");
        System.out.println("  [1] Register New Member");
        System.out.println("  [2] List All Members");
        System.out.println("  [0] Back");
        int choice = readInt("  Select: ");
        switch (choice) {
            case 1 -> {
                String name  = readString("  Name: ");
                String email = readString("  Email: ");
                String phone = readString("  Phone: ");
                try { bl.registerMember(name, email, phone); }
                catch (SQLException e) { System.out.println("  Error: " + e.getMessage()); }
            }
            case 2 -> bl.listAllMembers();
        }
    }

    private void bookMenu() throws SQLException {
        System.out.println("\n  ── Book Catalog ──");
        System.out.println("  [1] Add New Book");
        System.out.println("  [2] List All Books");
        System.out.println("  [3] Search by ISBN");
        System.out.println("  [0] Back");
        int choice = readInt("  Select: ");
        switch (choice) {
            case 1 -> {
                String isbn   = readString("  ISBN: ");
                String title  = readString("  Title: ");
                String author = readString("  Author: ");
                String genre  = readString("  Genre: ");
                try { bl.addBook(isbn, title, author, genre); }
                catch (SQLException e) { System.out.println("  Error: " + e.getMessage()); }
            }
            case 2 -> bl.listAllBooks();
            case 3 -> {
                String isbn = readString("  ISBN: ");
                bl.searchBookByIsbn(isbn);
            }
        }
    }

    private void loanMenu() throws SQLException {
        System.out.println("\n  ── Loan Operations ──");
        System.out.println("  [1] Process New Loan");
        System.out.println("  [2] Return Book");
        System.out.println("  [3] View All Loans");
        System.out.println("  [0] Back");
        int choice = readInt("  Select: ");
        switch (choice) {
            case 1 -> {
                bl.listAllMembers();
                int memberId = readInt("  MemberID: ");
                bl.listAllBooks();
                int bookId   = readInt("  BookID: ");
                String due   = LocalDate.now().plusDays(14).toString(); // default: 2-week loan
                System.out.printf("  Due date will be: %s (14-day loan)%n", due);
                String customDue = readString("  Press ENTER to accept or enter custom date (YYYY-MM-DD): ").trim();
                if (!customDue.isEmpty()) due = customDue;
                try {
                    int loanId = ts.processLoan(bookId, memberId, due);
                    System.out.println("  ✓ Loan created. LoanID = " + loanId);
                } catch (SQLException e) {
                    System.out.println("  ✗ Loan failed: " + e.getMessage());
                }
            }
            case 2 -> {
                bl.listAllLoans();
                int loanId = readInt("  LoanID to return: ");
                try {
                    ts.returnBook(loanId);
                    System.out.println("  ✓ Book returned successfully.");
                } catch (SQLException e) {
                    System.out.println("  ✗ Return failed: " + e.getMessage());
                }
            }
            case 3 -> bl.listAllLoans();
        }
    }

    private void queryMenu() throws SQLException {
        System.out.println("\n  ── Query & Reports ──");
        System.out.println("  [1] Active Loans by Member");
        System.out.println("  [2] Overdue Books");
        System.out.println("  [0] Back");
        int choice = readInt("  Select: ");
        switch (choice) {
            case 1 -> {
                int memberId = readInt("  MemberID: ");
                bl.listActiveLoansByMember(memberId);
            }
            case 2 -> bl.listOverdueLoans();
        }
    }

    private void transactionDemoMenu() throws SQLException {
        System.out.println("\n  ── Transaction Demonstrations ──");
        System.out.println("  [1] Demonstrate Rollback (Constraint Violation)");
        System.out.println("  [2] Simulate Savepoint (Partial Rollback)");
        System.out.println("  [0] Back");
        int choice = readInt("  Select: ");
        switch (choice) {
            case 1 -> {
                Connection conn = cm.getConnection();
                ts.demonstrateRollback(conn);
            }
            case 2 -> demonstrateSavepoint();
        }
    }

    /**
     * Demonstrates savepoint: inserts a book successfully, then tries an update
     * that violates a constraint — rolls back to the savepoint.
     */
    private void demonstrateSavepoint() throws SQLException {
        System.out.println("\n[DEMO] Savepoint Demonstration:");
        Connection conn = cm.getConnection();
        conn.setAutoCommit(false);
        java.sql.Savepoint sp = null;
        try {
            // Step 1 — succeeds
            try (java.sql.PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO Books(ISBN,Title,Author,Genre) VALUES(?,?,?,?)")) {
                ps.setString(1, "999-DEMO");
                ps.setString(2, "Demo Book");
                ps.setString(3, "Demo Author");
                ps.setString(4, "Demo");
                ps.executeUpdate();
                System.out.println("  Step 1: Book inserted (before savepoint).");
            }

            sp = conn.setSavepoint("SP1");
            System.out.println("  Savepoint 'SP1' set.");

            // Step 2 — violates CHECK constraint: ActiveLoans cannot be negative
            try (java.sql.PreparedStatement ps = conn.prepareStatement(
                    "UPDATE Members SET ActiveLoans = -99 WHERE MemberID = 1")) {
                ps.executeUpdate();
                System.out.println("  Step 2: Member updated (should not reach here).");
            }

            conn.commit();
        } catch (SQLException e) {
            System.out.println("  SQLException in Step 2: " + e.getMessage());
            if (sp != null) {
                conn.rollback(sp);
                System.out.println("  Rolled back to SP1 — book insert preserved; member NOT changed.");
            }
            conn.rollback(); // full rollback for demo cleanliness
            System.out.println("  Full rollback complete. Demo book removed.");
        } finally {
            conn.setAutoCommit(true);
        }
    }

    private void runBenchmarks() {
        System.out.println("\n  WARNING: Benchmarks insert thousands of records.");
        System.out.println("  This may take 1–3 minutes depending on hardware.");
        String confirm = readString("  Proceed? (yes/no): ").trim().toLowerCase();
        if (!confirm.equals("yes") && !confirm.equals("y")) {
            System.out.println("  Benchmark cancelled.");
            return;
        }
        try {
            pe.runAllBenchmarks();
        } catch (SQLException e) {
            System.out.println("  Benchmark error: " + e.getMessage());
            LOGGER.log(Level.SEVERE, "Benchmark failed", e);
        }
    }

    // ==================================================================
    // UI Utilities
    // ==================================================================

    private void printMainMenu() {
        System.out.println();
        System.out.println("  +==========================================+");
        System.out.println("  |   Library Loan Management System         |");
        System.out.println("  +==========================================+");
        System.out.println("  |  [1] Member Management                   |");
        System.out.println("  |  [2] Book Catalog                        |");
        System.out.println("  |  [3] Loan Operations                     |");
        System.out.println("  |  [4] Query & Reports                     |");
        System.out.println("  |  [5] Transaction Demonstrations          |");
        System.out.println("  |  [6] Run Performance Benchmarks          |");
        System.out.println("  |  [0] Exit                                |");
        System.out.println("  +==========================================+");
    }

    private String banner() {
        return "\n" +
               "  +======================================================+\n" +
               "  |     JDBC Library Management System w/ Apache Derby  |\n" +
               "  |     DIIJ Mini Project -- JDBC & Transaction Demo     |\n" +
               "  +======================================================+\n";
    }

    private int readInt(String prompt) {
        while (true) {
            System.out.print(prompt);
            try {
                String line = scanner.nextLine().trim();
                return Integer.parseInt(line);
            } catch (NumberFormatException e) {
                System.out.println("  Please enter a valid number.");
            }
        }
    }

    private String readString(String prompt) {
        System.out.print(prompt);
        return scanner.nextLine();
    }
}
