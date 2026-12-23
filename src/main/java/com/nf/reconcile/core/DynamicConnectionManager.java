package com.nf.reconcile.core;

import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Base64;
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

    public String getConfig(String key, String defaultValue) {
        String vmVal = System.getProperty(key);
        if (vmVal != null && !vmVal.isBlank()) {
            return vmVal.trim();
        }
        return props.getProperty(key, defaultValue).trim();
    }

    public Connection getConnection(String dbAlias) throws SQLException {
        String prefix = "db." + dbAlias.trim() + ".";
        String driver = getConfig(prefix + "driver", "");
        if (driver.isEmpty()) {
            throw new IllegalArgumentException("No database configuration found for alias: " + dbAlias);
        }

        try {
            Class.forName(driver);
        } catch (ClassNotFoundException e) {
            throw new RuntimeException("JDBC Driver not found for " + dbAlias + ": " + driver, e);
        }

        String dbType = getConfig(prefix + "databaseType", "").toLowerCase();
        if (dbType.contains("snowflake")) {
            return buildSnowflakeConnection(prefix);
        }
        return buildStandardJdbcConnection(prefix);
    }

    private Connection buildStandardJdbcConnection(String prefix) throws SQLException {
        String url = getConfig(prefix + "url", "");
        if (url.isEmpty()) {
            String host = getConfig(prefix + "host", "");
            String port = getConfig(prefix + "port", "1521");
            String dbName = getConfig(prefix + "dbname", "");
            url = String.format("jdbc:oracle:thin:@//%s:%s/%s", host, port, dbName);
        }

        Properties info = new Properties();
        info.setProperty("user", getConfig(prefix + "username", ""));
        info.setProperty("password", getConfig(prefix + "password", ""));
        return DriverManager.getConnection(url, info);
    }

    private Connection buildSnowflakeConnection(String prefix) throws SQLException {
        String host = getConfig(prefix + "host", "");
        String url = getConfig(prefix + "url", "jdbc:snowflake://");
        if (url.equals("jdbc:snowflake://") && !host.isEmpty()) {
            String port = getConfig(prefix + "port", "443");
            url = "jdbc:snowflake://" + host + ":" + port + "/";
        }

        Properties info = new Properties();
        info.put("user", getConfig(prefix + "username", ""));

        String account = getConfig(prefix + "accountname", "");
        if (!account.isEmpty()) info.put("account", account);

        String db = getConfig(prefix + "dbname", "");
        if (!db.isEmpty()) info.put("db", db);

        String schema = getConfig(prefix + "schemaname", "");
        if (!schema.isEmpty()) info.put("schema", schema);

        String warehouse = getConfig(prefix + "warehousename", "");
        if (!warehouse.isEmpty()) info.put("warehouse", warehouse);

        String keyFile = getConfig(prefix + "encryptionKeyFile", "");
        String passwordOrBase64Key = getConfig(prefix + "password", "");

        if (!keyFile.isEmpty()) {
            PrivateKey privateKey = loadPrivateKeyFromFile(keyFile);
            info.put("authenticator", "SNOWFLAKE_JWT");
            info.put("privateKey", privateKey);
        } else if (!passwordOrBase64Key.isEmpty()) {
            try {
                PrivateKey privateKey = parseBase64PrivateKey(passwordOrBase64Key);
                info.put("authenticator", "SNOWFLAKE_JWT");
                info.put("privateKey", privateKey);
            } catch (Exception notAKey) {
                info.put("password", passwordOrBase64Key);
            }
        }

        return DriverManager.getConnection(url, info);
    }

    private static PrivateKey loadPrivateKeyFromFile(String rawPath) {
        try {
            String normalized = rawPath.startsWith("~")
                    ? System.getProperty("user.home") + rawPath.substring(1)
                    : rawPath;
            Path path = Path.of(normalized).toAbsolutePath().normalize();
            if (!Files.exists(path)) {
                throw new IllegalStateException("Snowflake .p8 private key file not found at: " + path);
            }
            String content = Files.readString(path, StandardCharsets.UTF_8);
            return parseBase64PrivateKey(content);
        } catch (Exception e) {
            throw new RuntimeException("Failed to load Snowflake PrivateKey from file: " + rawPath, e);
        }
    }

    private static PrivateKey parseBase64PrivateKey(String rawKey) throws Exception {
        String cleaned = rawKey
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] decoded = Base64.getDecoder().decode(cleaned);
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(decoded);
        KeyFactory kf = KeyFactory.getInstance("RSA");
        return kf.generatePrivate(spec);
    }
}