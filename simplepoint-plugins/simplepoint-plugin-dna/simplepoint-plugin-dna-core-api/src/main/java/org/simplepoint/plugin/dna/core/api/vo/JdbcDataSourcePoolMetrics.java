package org.simplepoint.plugin.dna.core.api.vo;

/**
 * Live runtime HikariCP connection pool metrics for a managed JDBC datasource.
 */
public record JdbcDataSourcePoolMetrics(
    String dataSourceId,
    String code,
    String name,
    String environment,
    boolean readOnly,
    boolean poolInitialized,
    int activeConnections,
    int idleConnections,
    int totalConnections,
    int threadsAwaitingConnection,
    int maxPoolSize,
    int minIdle
) {}
