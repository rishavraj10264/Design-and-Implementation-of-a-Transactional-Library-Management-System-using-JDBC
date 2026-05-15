package com.library.connection;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Manages the lifecycle of the embedded Apache Derby database connection.
 * Handles initialization, schema creation, seed data population, and shutdown.
 */
public class ConnectionManager {

    private static final Logger LOGGER = Logger.getLogger(ConnectionManager.class.getName());

    private static final String DB_URL_CREATE = "jdbc:derby:librarydb;create=true";
    private static final String DB_URL_CONNECT = "jdbc:derby:librarydb";
    private static final String DB_URL_SHUTDOWN = "jdbc:derby:librarydb;shutdown=true";
    private static final String DRIVER_CLASS  = "org.apache.derby.jdbc.EmbeddedDriver";

    private Connection connection;
    private boolean schemaInitialized = false;

    /**
     * Loads the Derby embedded driver and opens a connection.
     */
    public void init() throws SQLException {
        try {
            Class.forName(DRIVER_CLASS);
        } catch (ClassNotFoundException e) {
            throw new SQLException("Apache Derby JDBC driver not found. Add derby.jar to classpath.", e);
        }

        connection = DriverManager.getConnection(DB_URL_CREATE);
        connection.setAutoCommit(true); // DDL uses auto-commit; DML will override per-operation

        if (!schemaExists()) {
            createSchema();
            seedData();
            schemaInitialized = true;
            LOGGER.info("Schema created and seed data inserted.");
        } else {
            LOGGER.info("Existing database detected — skipping schema creation.");
        }
    }

    /**
     * Returns the active connection. Reconnects if closed.
     */
    public Connection getConnection() throws SQLException {
        if (connection == null || connection.isClosed()) {
            connection = DriverManager.getConnection(DB_URL_CONNECT);
        }
        return connection;
    }

    /**
     * Checks whether the Members table already exists (proxy for schema existence).
     */
    private boolean schemaExists() {
        try {
            DatabaseMetaData meta = connection.getMetaData();
            try (ResultSet rs = meta.getTables(null, "APP", "MEMBERS", new String[]{"TABLE"})) {
                return rs.next();
            }
        } catch (SQLException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Schema DDL
    // ------------------------------------------------------------------

    private void createSchema() throws SQLException {
        try (Statement stmt = connection.createStatement()) {

            // Members table
            stmt.executeUpdate(
                "CREATE TABLE Members (" +
                "  MemberID     INT GENERATED ALWAYS AS IDENTITY PRIMARY KEY," +
                "  Name         VARCHAR(100) NOT NULL," +
                "  Email        VARCHAR(150) NOT NULL UNIQUE," +
                "  Phone        VARCHAR(20)," +
                "  JoinDate     DATE DEFAULT CURRENT_DATE," +
                "  ActiveLoans  INT DEFAULT 0 CHECK (ActiveLoans >= 0)" +
                ")"
            );

            // Books table
            stmt.executeUpdate(
                "CREATE TABLE Books (" +
                "  BookID       INT GENERATED ALWAYS AS IDENTITY PRIMARY KEY," +
                "  ISBN         VARCHAR(20)  NOT NULL UNIQUE," +
                "  Title        VARCHAR(200) NOT NULL," +
                "  Author       VARCHAR(100) NOT NULL," +
                "  Genre        VARCHAR(50)," +
                "  Available    BOOLEAN DEFAULT TRUE" +
                ")"
            );

            // Loans table
            stmt.executeUpdate(
                "CREATE TABLE Loans (" +
                "  LoanID       INT GENERATED ALWAYS AS IDENTITY PRIMARY KEY," +
                "  MemberID     INT  NOT NULL REFERENCES Members(MemberID)," +
                "  BookID       INT  NOT NULL REFERENCES Books(BookID)," +
                "  LoanDate     DATE DEFAULT CURRENT_DATE," +
                "  DueDate      DATE NOT NULL," +
                "  ReturnDate   DATE," +
                "  Status       VARCHAR(20) DEFAULT 'ACTIVE' CHECK (Status IN ('ACTIVE','RETURNED','OVERDUE'))" +
                ")"
            );

            // Indexes for performance
            stmt.executeUpdate("CREATE INDEX idx_books_isbn       ON Books(ISBN)");
            stmt.executeUpdate("CREATE INDEX idx_loans_memberid   ON Loans(MemberID)");
            stmt.executeUpdate("CREATE INDEX idx_loans_returndate ON Loans(ReturnDate)");
            stmt.executeUpdate("CREATE INDEX idx_loans_status     ON Loans(Status)");

            LOGGER.info("Tables and indexes created successfully.");
        }
    }

    // ------------------------------------------------------------------
    // Seed Data
    // ------------------------------------------------------------------

    private void seedData() throws SQLException {
        try (Statement stmt = connection.createStatement()) {

            // Members
            stmt.executeUpdate("INSERT INTO Members(Name, Email, Phone) VALUES ('Alice Johnson','alice@example.com','555-1001')");
            stmt.executeUpdate("INSERT INTO Members(Name, Email, Phone) VALUES ('Bob Smith','bob@example.com','555-1002')");
            stmt.executeUpdate("INSERT INTO Members(Name, Email, Phone) VALUES ('Carol White','carol@example.com','555-1003')");
            stmt.executeUpdate("INSERT INTO Members(Name, Email, Phone) VALUES ('David Brown','david@example.com','555-1004')");
            stmt.executeUpdate("INSERT INTO Members(Name, Email, Phone) VALUES ('Eva Martinez','eva@example.com','555-1005')");

            // Books
            stmt.executeUpdate("INSERT INTO Books(ISBN,Title,Author,Genre) VALUES ('978-0-06-112008-4','To Kill a Mockingbird','Harper Lee','Fiction')");
            stmt.executeUpdate("INSERT INTO Books(ISBN,Title,Author,Genre) VALUES ('978-0-7432-7356-5','1984','George Orwell','Dystopian')");
            stmt.executeUpdate("INSERT INTO Books(ISBN,Title,Author,Genre) VALUES ('978-0-14-028329-7','The Great Gatsby','F. Scott Fitzgerald','Classic')");
            stmt.executeUpdate("INSERT INTO Books(ISBN,Title,Author,Genre) VALUES ('978-0-06-093546-9','To Kill a Mockingbird (Alt)','Harper Lee','Fiction')");
            stmt.executeUpdate("INSERT INTO Books(ISBN,Title,Author,Genre) VALUES ('978-0-316-76948-0','The Catcher in the Rye','J.D. Salinger','Fiction')");
            stmt.executeUpdate("INSERT INTO Books(ISBN,Title,Author,Genre) VALUES ('978-0-7432-7357-2','Animal Farm','George Orwell','Satire')");
            stmt.executeUpdate("INSERT INTO Books(ISBN,Title,Author,Genre) VALUES ('978-0-452-28423-4','Brave New World','Aldous Huxley','Dystopian')");
            stmt.executeUpdate("INSERT INTO Books(ISBN,Title,Author,Genre) VALUES ('978-1-56619-909-4','The Hobbit','J.R.R. Tolkien','Fantasy')");
            stmt.executeUpdate("INSERT INTO Books(ISBN,Title,Author,Genre) VALUES ('978-0-618-00222-3','The Lord of the Rings','J.R.R. Tolkien','Fantasy')");
            stmt.executeUpdate("INSERT INTO Books(ISBN,Title,Author,Genre) VALUES ('978-0-7432-7358-9','Fahrenheit 451','Ray Bradbury','Dystopian')");

            LOGGER.info("Seed data inserted: 5 members, 10 books.");
        }
    }

    // ------------------------------------------------------------------
    // Shutdown
    // ------------------------------------------------------------------

    /**
     * Gracefully closes the connection and shuts down the embedded Derby engine.
     */
    public void shutdown() {
        // Close the current connection
        if (connection != null) {
            try {
                if (!connection.isClosed()) {
                    connection.close();
                }
            } catch (SQLException e) {
                LOGGER.log(Level.WARNING, "Error closing connection", e);
            }
        }

        // Shutdown Derby — this always throws XJ015 (expected)
        try {
            DriverManager.getConnection(DB_URL_SHUTDOWN);
        } catch (SQLException e) {
            String state = e.getSQLState();
            if ("XJ015".equals(state) || "08006".equals(state)) {
                LOGGER.info("Derby shut down normally (" + state + ").");
            } else {
                LOGGER.log(Level.WARNING, "Unexpected Derby shutdown error: " + state, e);
            }
        }
    }

    public boolean isSchemaInitialized() {
        return schemaInitialized;
    }
}
