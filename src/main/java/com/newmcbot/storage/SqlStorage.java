package com.newmcbot.storage;

import com.newmcbot.model.Binding;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite / MySQL 共用实现，单连接 + synchronized，绑定量级足够。
 */
public final class SqlStorage implements Storage {

    private final Logger logger;
    private final String url;
    private final String username;
    private final String password;
    private final boolean mysql;
    private final String prefix;

    private Connection connection;

    public SqlStorage(Logger logger, String url, String username, String password,
                      boolean mysql, String prefix) {
        this.logger = logger;
        this.url = url;
        this.username = username;
        this.password = password;
        this.mysql = mysql;
        this.prefix = prefix == null ? "" : prefix.replaceAll("[^A-Za-z0-9_]", "");
    }

    @Override
    public synchronized void init() throws Exception {
        Class.forName(mysql ? "com.mysql.cj.jdbc.Driver" : "org.sqlite.JDBC");
        connection = DriverManager.getConnection(url, username, password);
        connection.setAutoCommit(true);
        if (!mysql) {
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA journal_mode=WAL");
                statement.execute("PRAGMA busy_timeout=5000");
            }
        }
        createTables();
        logger.info("存储已就绪: " + (mysql ? "MySQL" : "SQLite"));
    }

    private void createTables() throws SQLException {
        List<String> ddl = new ArrayList<>();
        if (mysql) {
            ddl.add("CREATE TABLE IF NOT EXISTS " + table("binding") + " ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "member_openid VARCHAR(64) NOT NULL,"
                    + "player_name VARCHAR(32) NOT NULL,"
                    + "player_name_lower VARCHAR(32) NOT NULL,"
                    + "player_uuid CHAR(36) NULL,"
                    + "bound_at BIGINT NOT NULL,"
                    + "bound_group VARCHAR(64) NULL,"
                    + "UNIQUE KEY ux_player (player_name_lower),"
                    + "KEY ix_openid (member_openid)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            ddl.add("CREATE TABLE IF NOT EXISTS " + table("binding_log") + " ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "action VARCHAR(32) NOT NULL,"
                    + "member_openid VARCHAR(64) NULL,"
                    + "player_name VARCHAR(32) NULL,"
                    + "operator VARCHAR(64) NULL,"
                    + "at BIGINT NOT NULL,"
                    + "detail VARCHAR(255) NULL"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            ddl.add("CREATE TABLE IF NOT EXISTS " + table("bot_lease") + " ("
                    + "app_id VARCHAR(64) PRIMARY KEY,"
                    + "server_id VARCHAR(64) NOT NULL,"
                    + "instance_id VARCHAR(64) NOT NULL,"
                    + "expires_at BIGINT NOT NULL"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        } else {
            ddl.add("CREATE TABLE IF NOT EXISTS " + table("binding") + " ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "member_openid TEXT NOT NULL,"
                    + "player_name TEXT NOT NULL,"
                    + "player_name_lower TEXT NOT NULL,"
                    + "player_uuid TEXT,"
                    + "bound_at INTEGER NOT NULL,"
                    + "bound_group TEXT"
                    + ")");
            ddl.add("CREATE UNIQUE INDEX IF NOT EXISTS ux_" + rawPrefix() + "player ON "
                    + table("binding") + "(player_name_lower)");
            ddl.add("CREATE INDEX IF NOT EXISTS ix_" + rawPrefix() + "openid ON "
                    + table("binding") + "(member_openid)");
            ddl.add("CREATE TABLE IF NOT EXISTS " + table("binding_log") + " ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "action TEXT NOT NULL,"
                    + "member_openid TEXT,"
                    + "player_name TEXT,"
                    + "operator TEXT,"
                    + "at INTEGER NOT NULL,"
                    + "detail TEXT"
                    + ")");
            ddl.add("CREATE TABLE IF NOT EXISTS " + table("bot_lease") + " ("
                    + "app_id TEXT PRIMARY KEY,"
                    + "server_id TEXT NOT NULL,"
                    + "instance_id TEXT NOT NULL,"
                    + "expires_at INTEGER NOT NULL"
                    + ")");
        }

        try (Statement statement = connection.createStatement()) {
            for (String sql : ddl) {
                statement.execute(sql);
            }
        }
    }

    private String rawPrefix() {
        return prefix;
    }

    private String table(String name) {
        return prefix + name;
    }

    @Override
    public synchronized List<Binding> loadAll() {
        List<Binding> result = new ArrayList<>();
        String sql = "SELECT id, member_openid, player_name, player_name_lower, player_uuid, bound_at, bound_group FROM "
                + table("binding");
        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(readBinding(rs));
            }
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "读取绑定失败", e);
        }
        return result;
    }

    @Override
    public synchronized Binding findByPlayer(String playerNameLower) {
        String sql = "SELECT id, member_openid, player_name, player_name_lower, player_uuid, bound_at, bound_group "
                + "FROM " + table("binding") + " WHERE player_name_lower=?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, playerNameLower);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return readBinding(rs);
                }
            }
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "查询绑定失败", e);
        }
        return null;
    }

    @Override
    public synchronized boolean insert(Binding binding) {
        String sql = "INSERT INTO " + table("binding")
                + " (member_openid, player_name, player_name_lower, player_uuid, bound_at, bound_group)"
                + " VALUES (?,?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, binding.memberOpenid());
            ps.setString(2, binding.playerName());
            ps.setString(3, binding.playerNameLower());
            ps.setString(4, binding.playerUuid());
            ps.setLong(5, binding.boundAt());
            ps.setString(6, binding.boundGroup());
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            if (isDuplicate(e)) {
                return false;
            }
            logger.log(Level.SEVERE, "写入绑定失败", e);
            return false;
        }
    }

    @Override
    public synchronized boolean deleteByPlayer(String playerNameLower) {
        String sql = "DELETE FROM " + table("binding") + " WHERE player_name_lower=?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, playerNameLower);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "删除绑定失败", e);
            return false;
        }
    }

    @Override
    public synchronized int deleteByOpenid(String memberOpenid) {
        String sql = "DELETE FROM " + table("binding") + " WHERE member_openid=?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, memberOpenid);
            return ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "按 openid 删除绑定失败", e);
            return 0;
        }
    }

    @Override
    public synchronized void updateUuid(String playerNameLower, String uuid) {
        String sql = "UPDATE " + table("binding") + " SET player_uuid=? WHERE player_name_lower=?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.setString(2, playerNameLower);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "更新 UUID 失败", e);
        }
    }

    @Override
    public synchronized void log(String action, String memberOpenid, String playerName,
                                 String operator, String detail) {
        String sql = "INSERT INTO " + table("binding_log")
                + " (action, member_openid, player_name, operator, at, detail) VALUES (?,?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, action);
            ps.setString(2, memberOpenid);
            ps.setString(3, playerName);
            ps.setString(4, operator);
            ps.setLong(5, System.currentTimeMillis());
            ps.setString(6, detail);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "写审计日志失败", e);
        }
    }

    @Override
    public synchronized int countBindings() {
        String sql = "SELECT COUNT(*) FROM " + table("binding");
        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            return 0;
        }
    }

    @Override
    public synchronized boolean acquireLease(String appId, String serverId, String instanceId, long ttlMillis) {
        long now = System.currentTimeMillis();
        long expiresAt = now + ttlMillis;
        String update = "UPDATE " + table("bot_lease")
                + " SET server_id=?, instance_id=?, expires_at=? WHERE app_id=? AND (instance_id=? OR expires_at<?)";
        try (PreparedStatement ps = connection.prepareStatement(update)) {
            ps.setString(1, serverId);
            ps.setString(2, instanceId);
            ps.setLong(3, expiresAt);
            ps.setString(4, appId);
            ps.setString(5, instanceId);
            ps.setLong(6, now);
            if (ps.executeUpdate() > 0) {
                return true;
            }
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "获取租约失败", e);
            return false;
        }

        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT expires_at FROM " + table("bot_lease") + " WHERE app_id=?")) {
            ps.setString(1, appId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return false;
                }
            }
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "检查租约失败", e);
            return false;
        }

        String insert = "INSERT INTO " + table("bot_lease")
                + " (app_id, server_id, instance_id, expires_at) VALUES (?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(insert)) {
            ps.setString(1, appId);
            ps.setString(2, serverId);
            ps.setString(3, instanceId);
            ps.setLong(4, expiresAt);
            ps.executeUpdate();
            return true;
        } catch (SQLException e) {
            if (isDuplicate(e)) {
                return false;
            }
            logger.log(Level.SEVERE, "创建租约失败", e);
            return false;
        }
    }

    @Override
    public synchronized boolean renewLease(String appId, String instanceId, long ttlMillis) {
        String sql = "UPDATE " + table("bot_lease") + " SET expires_at=? WHERE app_id=? AND instance_id=?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setLong(1, System.currentTimeMillis() + ttlMillis);
            ps.setString(2, appId);
            ps.setString(3, instanceId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "续期租约失败", e);
            return false;
        }
    }

    @Override
    public synchronized void releaseLease(String appId, String instanceId) {
        String sql = "DELETE FROM " + table("bot_lease") + " WHERE app_id=? AND instance_id=?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, appId);
            ps.setString(2, instanceId);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.log(Level.WARNING, "释放租约失败", e);
        }
    }

    @Override
    public synchronized String leaseStatus(String appId) {
        String sql = "SELECT server_id, instance_id, expires_at FROM " + table("bot_lease") + " WHERE app_id=?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, appId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    long remain = (rs.getLong("expires_at") - System.currentTimeMillis()) / 1000L;
                    return "server=" + rs.getString("server_id")
                            + ", instance=" + rs.getString("instance_id")
                            + ", expiresIn=" + Math.max(0, remain) + "s";
                }
            }
        } catch (SQLException ignored) {
        }
        return "none";
    }

    private Binding readBinding(ResultSet rs) throws SQLException {
        return new Binding(
                rs.getLong("id"),
                rs.getString("member_openid"),
                rs.getString("player_name"),
                rs.getString("player_name_lower"),
                rs.getString("player_uuid"),
                rs.getLong("bound_at"),
                rs.getString("bound_group")
        );
    }

    private boolean isDuplicate(SQLException e) {
        if ("23505".equals(e.getSQLState())) {
            return true;
        }
        if (e.getErrorCode() == 1062 || e.getErrorCode() == 19) {
            return true;
        }
        String message = e.getMessage();
        return message != null && (message.contains("UNIQUE constraint failed") || message.contains("Duplicate entry"));
    }

    @Override
    public synchronized void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "关闭数据库失败", e);
            }
            connection = null;
        }
    }
}
