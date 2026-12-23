package com.nf.reconcile.core;

import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

public class DynamicConnectionManager {

    private final Properties props = new Properties();

    public DynamicConnectionManager(String propertiesPath) {
        try (InputStream in = new FileInputStream(propertiesPath)) {
            props.load(in);
        } catch (Exception e) {
            throw new RuntimeException("Failed to load DB properties from: " + propertiesPath, e);
        }
    }

    public Properties getProperties() {
        return props;
    }

    /**
     * Connects dynamically using db.<dbAlias>.* keys (e.g., "udrdalpha", "nfbeta")
     */
    public Connection getConnection(String dbAlias) throws SQLException {
        String prefix = "db." + dbAlias.trim() + ".";
        String driver = props.getProperty(prefix + "driver", "").trim();
        if (driver.isEmpty()) {
            throw new IllegalArgumentException("No database configuration found for alias: " + dbAlias);
        }

        try {
            Class.forName(driver);
        } catch (ClassNotFoundException e) {
            throw new RuntimeException("JDBC Driver not found for " + dbAlias + ": " + driver, e);
        }

        String dbType = props.getProperty(prefix + "databaseType", "").trim().toLowerCase();
        if ("snowflake".equals(dbType)) {
            return buildSnowflakeConnection(prefix);
        }
        return buildStandardJdbcConnection(prefix);
    }

    private Connection buildStandardJdbcConnection(String prefix) throws SQLException {
        String url = props.getProperty(prefix + "url", "").trim();
        if (url.isEmpty()) {
            String host = props.getProperty(prefix + "host", "").trim();
            String port = props.getProperty(prefix + "port", "1521").trim();
            String dbName = props.getProperty(prefix + "dbname", "").trim();
            url = String.format("jdbc:oracle:thin:@//%s:%s/%s", host, port, dbName);
        }

        Properties info = new Properties();
        info.setProperty("user", props.getProperty(prefix + "username", "").trim());
        info.setProperty("password", props.getProperty(prefix + "password", "").trim());
        return DriverManager.getConnection(url, info);
    }

    private Connection buildSnowflakeConnection(String prefix) throws SQLException {
        String host = props.getProperty(prefix + "host", "").trim();
        String url = props.getProperty(prefix + "url", "jdbc:snowflake://").trim();
        if (url.equals("jdbc:snowflake://") && !host.isEmpty()) {
            String port = props.getProperty(prefix + "port", "443").trim();
            url = "jdbc:snowflake://" + host + ":" + port + "/";
        }

        Properties info = new Properties();
        info.setProperty("user", props.getProperty(prefix + "username", "").trim());
        info.setProperty("account", props.getProperty(prefix + "accountname", "").trim());
        info.setProperty("db", props.getProperty(prefix + "dbname", "").trim());
        info.setProperty("schema", props.getProperty(prefix + "schemaname", "").trim());
        info.setProperty("warehouse", props.getProperty(prefix + "warehousename", "").trim());

        String keyFile = props.getProperty(prefix + "encryptionKeyFile", "").trim();
        if (!keyFile.isEmpty()) {
            info.setProperty("private_key_file", Path.of(keyFile).toAbsolutePath().toString());
            String keyPwd = props.getProperty(prefix + "encryptionKeyPassword", "").trim();
            if (!keyPwd.isEmpty()) {
                info.setProperty("private_key_file_pwd", keyPwd);
            }
        } else {
            String pwd = props.getProperty(prefix + "password", "").trim();
            if (!pwd.isEmpty()) {
                info.setProperty("password", pwd);
            }
        }
        return DriverManager.getConnection(url, info);
    }
}
