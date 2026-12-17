package tools;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import config.YamlConfig;
import database.note.NoteRowMapper;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.Jdbi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;

import static java.util.concurrent.TimeUnit.SECONDS;

/**
 * @author Frz (Big Daddy)
 * @author The Real Spookster - some modifications to this beautiful code
 * @author Ronan - some connection pool to this beautiful code
 */
public class DatabaseConnection {
    private static final Logger log = LoggerFactory.getLogger(DatabaseConnection.class);
    private static HikariDataSource dataSource;
    private static Jdbi jdbi;

    public static Connection getConnection() throws SQLException {
        if (dataSource == null) {
            throw new IllegalStateException("Unable to get connection - connection pool is uninitialized");
        }

        return dataSource.getConnection();
    }

    public static Handle getHandle() {
        if (jdbi == null) {
            throw new IllegalStateException("Unable to get handle - connection pool is uninitialized");
        }

        return jdbi.open();
    }

    private static String getDbUrl() {
        // Environment variables override what's defined in the config file
        // This feature is used for the Docker support
        String hostOverride = System.getenv("DB_HOST");
        String host = hostOverride != null ? hostOverride : YamlConfig.config.server.DB_HOST;
        String dbUrl = String.format(YamlConfig.config.server.DB_URL_FORMAT, host);
        return dbUrl;
    }

    private static HikariConfig getConfig() {
        HikariConfig config = new HikariConfig();

        config.setJdbcUrl(getDbUrl());
        config.setUsername(YamlConfig.config.server.DB_USER);
        config.setPassword(YamlConfig.config.server.DB_PASS);

        final int initFailTimeoutSeconds = YamlConfig.config.server.INIT_CONNECTION_POOL_TIMEOUT;
        config.setInitializationFailTimeout(SECONDS.toMillis(initFailTimeoutSeconds));

        int maximumPoolSize = getIntSetting("HIKARI_MAXIMUMPOOLSIZE", 50, 1, false);
        int minimumIdle = getIntSetting("HIKARI_MINIMUMIDLE", 10, 0, true);
        if (minimumIdle > maximumPoolSize) {
            throw new IllegalArgumentException("HIKARI_MINIMUMIDLE cannot exceed HIKARI_MAXIMUMPOOLSIZE");
        }

        config.setMaximumPoolSize(maximumPoolSize);
        config.setMinimumIdle(minimumIdle);
        config.setConnectionTimeout(getLongSetting("HIKARI_CONNECTIONTIMEOUT", 30000, 250, false));
        config.setIdleTimeout(getLongSetting("HIKARI_IDLETIMEOUT", 600000, 10000, true));
        config.setMaxLifetime(getLongSetting("HIKARI_MAXLIFETIME", 1800000, 30000, true));

        config.addDataSourceProperty("cachePrepStmts", true);
        config.addDataSourceProperty("prepStmtCacheSize", 25);
        config.addDataSourceProperty("prepStmtCacheSqlLimit", 2048);

        return config;
    }

    private static int getIntSetting(String name, int defaultValue, int minimum, boolean allowZero) {
        long value = getLongSetting(name, defaultValue, minimum, allowZero);
        if (value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(name + " must not exceed " + Integer.MAX_VALUE);
        }
        return (int) value;
    }

    private static long getLongSetting(String name, long defaultValue, long minimum, boolean allowZero) {
        return parseLongSetting(name, System.getenv(name), defaultValue, minimum, allowZero);
    }

    static long parseLongSetting(String name, String value, long defaultValue, long minimum, boolean allowZero) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }

        final long parsed;
        try {
            parsed = Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be an integer", e);
        }

        if (parsed < 0 || (parsed == 0 && !allowZero) || (parsed > 0 && parsed < minimum)) {
            String range = allowZero ? "0 or at least " + minimum : "at least " + minimum;
            throw new IllegalArgumentException(name + " must be " + range);
        }
        return parsed;
    }

    /**
     * Initiate connection to the database
     *
     * @return true if connection to the database initiated successfully, false if not successful
     */
    public static boolean initializeConnectionPool() {
        if (dataSource != null) {
            return true;
        }

        final HikariConfig config = getConfig();
        log.info("Initializing database connection pool.");
        Instant initStart = Instant.now();
        try {
            dataSource = new HikariDataSource(config);
            initializeJdbi(dataSource);
            long initDuration = Duration.between(initStart, Instant.now()).toMillis();
            log.info("Connection pool initialized in {} ms", initDuration);
            return true;
        } catch (Exception e) {
            long timeout = Duration.between(initStart, Instant.now()).getSeconds();
            log.error("Failed to initialize database connection pool. Gave up after {} seconds.", timeout);
        }

        // Timed out - failed to initialize
        return false;
    }

    private static void initializeJdbi(DataSource dataSource) {
        jdbi = Jdbi.create(dataSource)
                .registerRowMapper(new NoteRowMapper());
    }
}
