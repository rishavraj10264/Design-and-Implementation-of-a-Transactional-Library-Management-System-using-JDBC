package com.library.business;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.logging.Logger;

import com.library.connection.ConnectionManager;

/**
 * Implements all business operations for the Library Loan Management System.
 * Uses PreparedStatements exclusively. Resource cleanup via try-with-resources.
 */
public class BusinessLogic {

    private static final Logger LOGGER = Logger.getLogger(BusinessLogic.class.getName());

    private final ConnectionManager cm;

    public BusinessLogic(ConnectionManager cm) {
        this.cm = cm;
    }

    // ==================================================================
    // MEMBER OPERATIONS
    // ==================================================================

    public int registerMember(String name, String email, String phone) throws SQLException {
        String sql = "INSERT INTO Members(Name, Email, Phone) VALUES (?, ?, ?)";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, new String[]{"MEMBERID"})) {
            ps.setString(1, name);
            ps.setString(2, email);
            ps.setString(3, phone);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    int id = keys.getInt(1);
                    System.out.println("  Member registered successfully. MemberID = " + id);
                    return id;
                }
            }
        }
        throw new SQLException("Member registration failed — no ID returned.");
    }

    public void listAllMembers() throws SQLException {
        String sql = "SELECT MemberID, Name, Email, Phone, ActiveLoans FROM Members ORDER BY MemberID";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            System.out.println("\n" + separator());
            System.out.printf("  %-6s %-25s %-30s %-15s %s%n",
                    "ID", "Name", "Email", "Phone", "ActiveLoans");
            System.out.println(separator());
            boolean found = false;
            while (rs.next()) {
                found = true;
                System.out.printf("  %-6d %-25s %-30s %-15s %d%n",
                        rs.getInt("MemberID"), rs.getString("Name"),
                        rs.getString("Email"),  rs.getString("Phone"),
                        rs.getInt("ActiveLoans"));
            }
            if (!found) System.out.println("  (No members found)");
            System.out.println(separator());
        }
    }

    // ==================================================================
    // BOOK OPERATIONS
    // ==================================================================

    public int addBook(String isbn, String title, String author, String genre) throws SQLException {
        String sql = "INSERT INTO Books(ISBN, Title, Author, Genre) VALUES (?, ?, ?, ?)";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, new String[]{"BOOKID"})) {
            ps.setString(1, isbn);
            ps.setString(2, title);
            ps.setString(3, author);
            ps.setString(4, genre);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    int id = keys.getInt(1);
                    System.out.println("  Book added successfully. BookID = " + id);
                    return id;
                }
            }
        }
        throw new SQLException("Book insertion failed — no ID returned.");
    }

    public void listAllBooks() throws SQLException {
        String sql = "SELECT BookID, ISBN, Title, Author, Genre, Available FROM Books ORDER BY BookID";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            System.out.println("\n" + separator());
            System.out.printf("  %-6s %-22s %-35s %-25s %-12s %s%n",
                    "ID", "ISBN", "Title", "Author", "Genre", "Available");
            System.out.println(separator());
            boolean found = false;
            while (rs.next()) {
                found = true;
                System.out.printf("  %-6d %-22s %-35s %-25s %-12s %s%n",
                        rs.getInt("BookID"), rs.getString("ISBN"),
                        truncate(rs.getString("Title"), 33),
                        truncate(rs.getString("Author"), 23),
                        rs.getString("Genre"),
                        rs.getBoolean("Available") ? "Yes" : "No");
            }
            if (!found) System.out.println("  (No books found)");
            System.out.println(separator());
        }
    }

    public void searchBookByIsbn(String isbn) throws SQLException {
        String sql = "SELECT BookID, ISBN, Title, Author, Genre, Available FROM Books WHERE ISBN = ?";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, isbn);
            try (ResultSet rs = ps.executeQuery()) {
                System.out.println("\n" + separator());
                if (rs.next()) {
                    System.out.printf("  BookID: %d%n  ISBN: %s%n  Title: %s%n  Author: %s%n  Genre: %s%n  Available: %s%n",
                            rs.getInt("BookID"), rs.getString("ISBN"), rs.getString("Title"),
                            rs.getString("Author"), rs.getString("Genre"),
                            rs.getBoolean("Available") ? "Yes" : "No");
                } else {
                    System.out.println("  No book found with ISBN: " + isbn);
                }
                System.out.println(separator());
            }
        }
    }

    // ==================================================================
    // LOAN QUERY OPERATIONS
    // ==================================================================

    public void listActiveLoansByMember(int memberId) throws SQLException {
        String sql =
            "SELECT L.LoanID, B.Title, B.ISBN, L.LoanDate, L.DueDate, L.Status " +
            "FROM Loans L JOIN Books B ON L.BookID = B.BookID " +
            "WHERE L.MemberID = ? AND L.Status = 'ACTIVE' " +
            "ORDER BY L.LoanDate";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, memberId);
            try (ResultSet rs = ps.executeQuery()) {
                System.out.println("\n" + separator());
                System.out.printf("  Active Loans for MemberID %d:%n", memberId);
                System.out.printf("  %-8s %-35s %-22s %-12s %-12s %s%n",
                        "LoanID", "Title", "ISBN", "LoanDate", "DueDate", "Status");
                System.out.println(separator());
                boolean found = false;
                while (rs.next()) {
                    found = true;
                    System.out.printf("  %-8d %-35s %-22s %-12s %-12s %s%n",
                            rs.getInt("LoanID"), truncate(rs.getString("Title"), 33),
                            rs.getString("ISBN"), rs.getDate("LoanDate"),
                            rs.getDate("DueDate"), rs.getString("Status"));
                }
                if (!found) System.out.println("  (No active loans for this member)");
                System.out.println(separator());
            }
        }
    }

    public void listOverdueLoans() throws SQLException {
        String sql =
            "SELECT L.LoanID, M.Name, M.Email, B.Title, L.DueDate, L.Status " +
            "FROM Loans L " +
            "JOIN Members M ON L.MemberID = M.MemberID " +
            "JOIN Books   B ON L.BookID   = B.BookID " +
            "WHERE L.Status = 'ACTIVE' AND L.DueDate < CURRENT_DATE " +
            "ORDER BY L.DueDate";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            System.out.println("\n" + separator());
            System.out.println("  OVERDUE LOANS");
            System.out.printf("  %-8s %-25s %-30s %-30s %-12s%n",
                    "LoanID", "Member", "Email", "Book", "DueDate");
            System.out.println(separator());
            boolean found = false;
            while (rs.next()) {
                found = true;
                System.out.printf("  %-8d %-25s %-30s %-30s %-12s%n",
                        rs.getInt("LoanID"), rs.getString("Name"),
                        rs.getString("Email"),
                        truncate(rs.getString("Title"), 28),
                        rs.getDate("DueDate"));
            }
            if (!found) System.out.println("  (No overdue loans — great!)");
            System.out.println(separator());
        }
    }

    public void listAllLoans() throws SQLException {
        String sql =
            "SELECT L.LoanID, M.Name, B.Title, L.LoanDate, L.DueDate, L.ReturnDate, L.Status " +
            "FROM Loans L " +
            "JOIN Members M ON L.MemberID = M.MemberID " +
            "JOIN Books   B ON L.BookID   = B.BookID " +
            "ORDER BY L.LoanID";
        try (Connection conn = cm.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            System.out.println("\n" + separator());
            System.out.printf("  %-8s %-22s %-28s %-12s %-12s %-12s %s%n",
                    "LoanID", "Member", "Book", "LoanDate", "DueDate", "ReturnDate", "Status");
            System.out.println(separator());
            boolean found = false;
            while (rs.next()) {
                found = true;
                System.out.printf("  %-8d %-22s %-28s %-12s %-12s %-12s %s%n",
                        rs.getInt("LoanID"),
                        truncate(rs.getString("Name"), 20),
                        truncate(rs.getString("Title"), 26),
                        rs.getDate("LoanDate"),
                        rs.getDate("DueDate"),
                        rs.getDate("ReturnDate") != null ? rs.getDate("ReturnDate").toString() : "-",
                        rs.getString("Status"));
            }
            if (!found) System.out.println("  (No loans recorded yet)");
            System.out.println(separator());
        }
    }

    // ------------------------------------------------------------------
    // Utilities
    // ------------------------------------------------------------------

    private String separator() {
        return "  " + "-".repeat(120);
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
