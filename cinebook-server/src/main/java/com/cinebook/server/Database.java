package com.cinebook.server;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import org.h2.tools.RunScript;
import org.h2.jdbcx.JdbcConnectionPool;

final class Database implements AutoCloseable {
    private final JdbcConnectionPool connections;

    Database(String url) throws SQLException, IOException {
        connections = JdbcConnectionPool.create(url,"sa","");
        try (Connection connection = open();
             Reader schema = resource("/schema.sql")) {
            RunScript.execute(connection, schema);
        } catch (SQLException | IOException e) { connections.dispose(); throw e; }
    }

    Connection open() throws SQLException {
        return connections.getConnection();
    }

    @Override public void close() { connections.dispose(); }

    static Reader resource(String path) throws IOException {
        InputStream stream = Database.class.getResourceAsStream(path);
        if (stream == null) throw new FileNotFoundException(path);
        return new InputStreamReader(stream, StandardCharsets.UTF_8);
    }

    static int update(Connection connection, String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = prepare(connection, sql, parameters)) {
            return statement.executeUpdate();
        }
    }

    static String[][] rows(Connection connection, String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = prepare(connection, sql, parameters);
             ResultSet result = statement.executeQuery()) {
            int columns = result.getMetaData().getColumnCount();
            List<String[]> rows = new ArrayList<>();
            while (result.next()) {
                String[] row = new String[columns];
                for (int i = 0; i < columns; i++) row[i] = Objects.toString(result.getString(i + 1), "");
                rows.add(row);
            }
            return rows.toArray(String[][]::new);
        }
    }

    static long insert(Connection connection, String sql, Object... parameters) throws SQLException {
        try (PreparedStatement statement = prepare(connection, sql, parameters)) {
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Missing generated key");
                return keys.getLong(1);
            }
        }
    }

    private static PreparedStatement prepare(Connection connection, String sql, Object... parameters)
        throws SQLException {
        PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
        try {
            for (int i = 0; i < parameters.length; i++) statement.setObject(i + 1, parameters[i]);
            return statement;
        } catch (SQLException e) {
            statement.close();
            throw e;
        }
    }
}
