package com.library.transaction;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.library.connection.ConnectionManager;

/**
 * Handles explicit JDBC transaction boundaries, savepoints, commits, and rollbacks.
 * Demonstrates ACID transaction management for the Library Loan Management System.
 */
public class TransactionService {

    private static final Logger LOGGER = Logger.getLogger(TransactionService.class.getName());

    private final ConnectionManager cm;

    public TransactionService(ConnectionManager cm) {
        this.cm = cm;
    }

    // ------------------------------------------------------------------
    // Core Multi-Step Transactional Operation
    // ------------------------------------------------------------------

    /**
     * Processes a book loan in a single ACID transaction.
     * Steps:
     *   1. Verify book availability
     *   2. Update book status (Available = false)
     *   3. Insert a Loan record (savepoint here)
     *   4. Update member's ActiveLoans count
     *
     * Uses a savepoint before step 4 so that if the member update fails,
     * only the loan insertion is rolled back, leaving the transaction open
     * for corrective action before the final rollback.
     *
     * @return the generated LoanID, or -1 on failure
     */
    public int processLoan(int bookId, int memberId, String dueDate) throws SQLException {
        Connection conn = cm.getConnection();
        conn.setAutoCommit(false);

        Savepoint afterLoanInsert = null;
        int loanId = -1;

        try {
            // Step 1: Verify book availability
            if (!isBookAvailable(conn, bookId)) {
                throw new SQLException("Book ID " + bookId + " is not available for loan.");
            }

            // Step 2: Mark book as unavailable
            updateBookAvailability(conn, bookId, false);

            // Step 3: Insert loan record
            loanId = insertLoan(conn, memberId, bookId, dueDate);

            // Savepoint — partial rollback target if member update fails
            afterLoanInsert = conn.setSavepoint("AFTER_LOAN_INSERT");

            // Step 4: Increment member's active loan count
            updateMemberActiveLoans(conn, memberId, +1);

            conn.commit();
            LOGGER.info("Loan processed successfully. LoanID=" + loanId);
            return loanId;

        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Loan transaction failed: " + e.getMessage());

            // Demonstrate savepoint: if we have the savepoint and the error is in step 4
            // roll back only to savepoint (undo member update but keep loan for demonstration),
            // then roll back fully to maintain consistency.
            if (afterLoanInsert != null) {
                try {
                    conn.rollback(afterLoanInsert);
                    LOGGER.info("Rolled back to savepoint AFTER_LOAN_INSERT.");
                } catch (SQLException se) {
                    LOGGER.log(Level.SEVERE, "Savepoint rollback failed", se);
                }
            }

            // Full rollback
            try {
                conn.rollback();
                LOGGER.info("Full transaction rolled back.");
            } catch (SQLException re) {
                LOGGER.log(Level.SEVERE, "Full rollback failed", re);
            }

            throw e; // re-throw so callers can report the error
        } finally {
            conn.setAutoCommit(true);
        }
    }

    /**
     * Returns a book: marks it available, updates member loan count, sets return date.
     */
    public void returnBook(int loanId) throws SQLException {
        Connection conn = cm.getConnection();
        conn.setAutoCommit(false);

        try {
            // Get loan details
            int[] ids = getLoanDetails(conn, loanId);
            if (ids == null) {
                throw new SQLException("Loan ID " + loanId + " not found or already returned.");
            }
            int memberId = ids[0];
            int bookId   = ids[1];

            // Mark loan as returned
            updateLoanStatus(conn, loanId, "RETURNED");

            // Mark book as available
            updateBookAvailability(conn, bookId, true);

            // Decrement member active loans
            updateMemberActiveLoans(conn, memberId, -1);

            conn.commit();
            LOGGER.info("Book returned. LoanID=" + loanId);

        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Return transaction failed: " + e.getMessage());
            try { conn.rollback(); } catch (SQLException re) { LOGGER.log(Level.SEVERE, "Rollback failed", re); }
            throw e;
        } finally {
            conn.setAutoCommit(true);
        }
    }

    // ------------------------------------------------------------------
    // Helper Methods
    // ------------------------------------------------------------------

    private boolean isBookAvailable(Connection conn, int bookId) throws SQLException {
        String sql = "SELECT Available FROM Books WHERE BookID = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, bookId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getBoolean(1);
                throw new SQLException("Book ID " + bookId + " does not exist.");
            }
        }
    }

    private void updateBookAvailability(Connection conn, int bookId, boolean available) throws SQLException {
        String sql = "UPDATE Books SET Available = ? WHERE BookID = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, available);
            ps.setInt(2, bookId);
            ps.executeUpdate();
        }
    }

    private int insertLoan(Connection conn, int memberId, int bookId, String dueDate) throws SQLException {
        String sql = "INSERT INTO Loans(MemberID, BookID, DueDate) VALUES (?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, new String[]{"LOANID"})) {
            ps.setInt(1, memberId);
            ps.setInt(2, bookId);
            ps.setDate(3, java.sql.Date.valueOf(dueDate));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) return keys.getInt(1);
                throw new SQLException("Failed to retrieve generated LoanID.");
            }
        }
    }

    private void updateMemberActiveLoans(Connection conn, int memberId, int delta) throws SQLException {
        String sql = "UPDATE Members SET ActiveLoans = ActiveLoans + ? WHERE MemberID = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, delta);
            ps.setInt(2, memberId);
            int rows = ps.executeUpdate();
            if (rows == 0) throw new SQLException("Member ID " + memberId + " not found.");
        }
    }

    private void updateLoanStatus(Connection conn, int loanId, String status) throws SQLException {
        String sql = "UPDATE Loans SET Status = ?, ReturnDate = CURRENT_DATE WHERE LoanID = ? AND Status = 'ACTIVE'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setInt(2, loanId);
            int rows = ps.executeUpdate();
            if (rows == 0) throw new SQLException("Loan ID " + loanId + " is not active or does not exist.");
        }
    }

    /** Returns [memberID, bookID] or null if loan not found / already returned. */
    private int[] getLoanDetails(Connection conn, int loanId) throws SQLException {
        String sql = "SELECT MemberID, BookID FROM Loans WHERE LoanID = ? AND Status = 'ACTIVE'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, loanId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new int[]{rs.getInt(1), rs.getInt(2)};
                return null;
            }
        }
    }

    /**
     * Simulates a constraint violation scenario for demonstration purposes.
     * Tries to insert a duplicate ISBN — expected to throw and trigger rollback.
     */
    public void demonstrateRollback(Connection conn) {
        System.out.println("\n[DEMO] Simulating constraint violation (duplicate ISBN)...");
        try {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO Books(ISBN,Title,Author,Genre) VALUES(?,?,?,?)")) {
                ps.setString(1, "978-0-06-112008-4"); // duplicate ISBN
                ps.setString(2, "Duplicate Book");
                ps.setString(3, "Test Author");
                ps.setString(4, "Test");
                ps.executeUpdate();
                conn.commit();
            }
        } catch (SQLException e) {
            System.out.println("[DEMO] SQLException caught: " + e.getMessage());
            try {
                conn.rollback();
                System.out.println("[DEMO] Transaction rolled back. Database integrity preserved.");
            } catch (SQLException re) {
                System.out.println("[DEMO] Rollback failed: " + re.getMessage());
            }
        } finally {
            try { conn.setAutoCommit(true); } catch (SQLException ignored) {}
        }
    }
}
