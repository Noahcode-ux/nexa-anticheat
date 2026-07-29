package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class DatabaseManager {
    private final NexaAC plugin;
    private Connection connection;

    private String host;
    private int port;
    private String database;
    private String username;
    private String password;

    public DatabaseManager(NexaAC plugin) {
        this.plugin = plugin;
        this.host = plugin.getConfig().getString("mysql.host", "localhost");
        this.port = plugin.getConfig().getInt("mysql.port", 3306);
        this.database = plugin.getConfig().getString("mysql.database", "");
        this.username = plugin.getConfig().getString("mysql.username", "");
        this.password = plugin.getConfig().getString("mysql.password", "");
    }

    public void connect() throws SQLException {
        if (host.isEmpty() || database.isEmpty() || username.isEmpty() || password.isEmpty() || password.contains("YOUR_DB_PASSWORD")) {
            plugin.getLogger().severe("=================================================");
            plugin.getLogger().severe("  MYSQL DATABASE NOT CONFIGURED!");
            plugin.getLogger().severe("  Please check and update your mysql block in config.yml.");
            plugin.getLogger().severe("=================================================");
            throw new SQLException("MySQL is unconfigured.");
        }

        if (connection != null && !connection.isClosed()) {
            return;
        }
        
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            plugin.getLogger().warning("MySQL driver not found, falling back to legacy driver...");
            try {
                Class.forName("com.mysql.jdbc.Driver");
            } catch (ClassNotFoundException ex) {
                plugin.getLogger().severe("No MySQL driver available!");
            }
        }
        
        String url = "jdbc:mysql://" + host + ":" + port + "/" + database + "?useSSL=false&autoReconnect=true";
        connection = DriverManager.getConnection(url, username, password);
        plugin.getLogger().info("Connected to MySQL Database successfully!");
        
        createTables();
    }

    public void disconnect() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        }
    }

    private void createTables() {
        String query = "CREATE TABLE IF NOT EXISTS ban_history (" +
                "player_name VARCHAR(16) PRIMARY KEY, " +
                "history_json TEXT" +
                ");";
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.execute();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public void saveHistory(String playerName, String json) {
        String query = "INSERT INTO ban_history (player_name, history_json) VALUES (?, ?) " +
                       "ON DUPLICATE KEY UPDATE history_json = ?;";
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, playerName.toLowerCase());
            statement.setString(2, json);
            statement.setString(3, json);
            statement.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public String getHistory(String playerName) {
        String query = "SELECT history_json FROM ban_history WHERE player_name = ?;";
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, playerName.toLowerCase());
            ResultSet rs = statement.executeQuery();
            if (rs.next()) {
                return rs.getString("history_json");
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return null;
    }
}
