package org.simplepoint.plugin.dna.core.api.vo;

/**
 * Curated built-in JDBC driver preset for one-click driver creation and URL assembly.
 */
public record JdbcDriverPreset(
    String code,
    String name,
    String databaseType,
    String category,
    String driverClassName,
    String defaultVersion,
    String mavenCoordinates,
    String downloadUrl,
    String jdbcUrlTemplate,
    String jdbcUrlPattern,
    Integer defaultPort,
    String defaultDatabase,
    String description
) {}
