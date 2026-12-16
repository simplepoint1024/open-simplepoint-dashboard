package org.simplepoint.plugin.dna.core.service.support;

import java.util.List;
import org.simplepoint.plugin.dna.core.api.vo.JdbcDriverPreset;

/**
 * Curated catalog of popular database JDBC driver presets for one-click onboarding.
 */
public final class JdbcDriverPresetCatalog {

  private static final List<JdbcDriverPreset> PRESETS = List.of(
      new JdbcDriverPreset(
          "postgresql",
          "PostgreSQL JDBC Driver",
          "postgresql",
          "RELATIONAL",
          "org.postgresql.Driver",
          "42.7.5",
          "org.postgresql:postgresql:42.7.5",
          "https://repo1.maven.org/maven2/org/postgresql/postgresql/42.7.5/postgresql-42.7.5.jar",
          "jdbc:postgresql://{host}:{port}/{database}",
          "^jdbc:postgresql:.*$",
          5432,
          "postgres",
          "PostgreSQL 官方 JDBC 驱动（支持 PG 12+）"
      ),
      new JdbcDriverPreset(
          "mysql",
          "MySQL Connector/J",
          "mysql",
          "RELATIONAL",
          "com.mysql.cj.jdbc.Driver",
          "9.2.0",
          "com.mysql:mysql-connector-j:9.2.0",
          "https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/9.2.0/mysql-connector-j-9.2.0.jar",
          "jdbc:mysql://{host}:{port}/{database}?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai",
          "^jdbc:mysql:.*$",
          3306,
          "mysql",
          "MySQL 8+/9+ 官方 JDBC 驱动，同样适用于 TiDB / Doris / StarRocks"
      ),
      new JdbcDriverPreset(
          "mariadb",
          "MariaDB Connector/J",
          "mariadb",
          "RELATIONAL",
          "org.mariadb.jdbc.Driver",
          "3.5.2",
          "org.mariadb.jdbc:mariadb-java-client:3.5.2",
          "https://repo1.maven.org/maven2/org/mariadb/jdbc/mariadb-java-client/3.5.2/mariadb-java-client-3.5.2.jar",
          "jdbc:mariadb://{host}:{port}/{database}",
          "^jdbc:mariadb:.*$",
          3306,
          "mysql",
          "MariaDB 官方 JDBC 驱动"
      ),
      new JdbcDriverPreset(
          "oracle",
          "Oracle JDBC (ojdbc11)",
          "oracle",
          "RELATIONAL",
          "oracle.jdbc.OracleDriver",
          "23.6.0.24.10",
          "com.oracle.database.jdbc:ojdbc11:23.6.0.24.10",
          "https://repo1.maven.org/maven2/com/oracle/database/jdbc/ojdbc11/23.6.0.24.10/ojdbc11-23.6.0.24.10.jar",
          "jdbc:oracle:thin:@//{host}:{port}/{database}",
          "^jdbc:oracle:.*$",
          1521,
          "ORCLPDB1",
          "Oracle Database 19c/21c/23ai 官方驱动；如需字符集扩展可附加 orai18n 依赖 JAR"
      ),
      new JdbcDriverPreset(
          "sqlserver",
          "Microsoft SQL Server JDBC",
          "sqlserver",
          "RELATIONAL",
          "com.microsoft.sqlserver.jdbc.SQLServerDriver",
          "12.8.1.jre11",
          "com.microsoft.sqlserver:mssql-jdbc:12.8.1.jre11",
          "https://repo1.maven.org/maven2/com/microsoft/sqlserver/mssql-jdbc/12.8.1.jre11/mssql-jdbc-12.8.1.jre11.jar",
          "jdbc:sqlserver://{host}:{port};databaseName={database};encrypt=false;trustServerCertificate=true",
          "^jdbc:sqlserver:.*$",
          1433,
          "master",
          "Microsoft SQL Server 官方 JDBC 驱动"
      ),
      new JdbcDriverPreset(
          "dameng",
          "达梦数据库 Dameng DM8",
          "dm",
          "DOMESTIC",
          "dm.jdbc.driver.DmDriver",
          "8.1.3.162",
          "com.dameng:DmJdbcDriver18:8.1.3.162",
          "https://repo1.maven.org/maven2/com/dameng/DmJdbcDriver18/8.1.3.162/DmJdbcDriver18-8.1.3.162.jar",
          "jdbc:dm://{host}:{port}/{database}",
          "^jdbc:dm:.*$",
          5236,
          "SYSDBA",
          "达梦 DM8 国产数据库 JDBC 驱动"
      ),
      new JdbcDriverPreset(
          "kingbase",
          "人大金仓 KingbaseES V8/V9",
          "kingbase",
          "DOMESTIC",
          "com.kingbase8.Driver",
          "8.6.0",
          "cn.com.kingbase:kingbase8:8.6.0",
          "",
          "jdbc:kingbase8://{host}:{port}/{database}",
          "^jdbc:kingbase8?:.*$",
          54321,
          "test",
          "人大金仓 KingbaseES 驱动（建议上传本地官方 JAR 或配置内网 Maven 仓库）"
      ),
      new JdbcDriverPreset(
          "opengauss",
          "华为 openGauss / GaussDB",
          "gaussdb",
          "DOMESTIC",
          "org.opengauss.Driver",
          "6.0.0",
          "org.opengauss:opengauss-jdbc:6.0.0",
          "https://repo1.maven.org/maven2/org/opengauss/opengauss-jdbc/6.0.0/opengauss-jdbc-6.0.0.jar",
          "jdbc:opengauss://{host}:{port}/{database}",
          "^jdbc:(?:opengauss|gaussdb):.*$",
          5432,
          "postgres",
          "openGauss / 华为 GaussDB JDBC 驱动"
      ),
      new JdbcDriverPreset(
          "oceanbase",
          "OceanBase JDBC Driver",
          "oceanbase",
          "DOMESTIC",
          "com.oceanbase.jdbc.Driver",
          "2.4.12",
          "com.oceanbase:oceanbase-client:2.4.12",
          "https://repo1.maven.org/maven2/com/oceanbase/oceanbase-client/2.4.12/oceanbase-client-2.4.12.jar",
          "jdbc:oceanbase://{host}:{port}/{database}",
          "^jdbc:oceanbase:.*$",
          2881,
          "test",
          "OceanBase 官方驱动（兼容 MySQL 租户与 Oracle 租户模式）"
      ),
      new JdbcDriverPreset(
          "doris",
          "Apache Doris / StarRocks",
          "doris",
          "OLAP",
          "com.mysql.cj.jdbc.Driver",
          "9.2.0",
          "com.mysql:mysql-connector-j:9.2.0",
          "https://repo1.maven.org/maven2/com/mysql/mysql-connector-j/9.2.0/mysql-connector-j-9.2.0.jar",
          "jdbc:mysql://{host}:{port}/{database}?useUnicode=true&characterEncoding=utf8",
          "^jdbc:mysql:.*$",
          9030,
          "default_cluster:demo",
          "Apache Doris / StarRocks 实时数仓（兼容 MySQL 协议 9030 端口）"
      ),
      new JdbcDriverPreset(
          "clickhouse",
          "ClickHouse JDBC (all-in-one)",
          "clickhouse",
          "OLAP",
          "com.clickhouse.jdbc.ClickHouseDriver",
          "0.7.2",
          "com.clickhouse:clickhouse-jdbc:0.7.2:all",
          "https://repo1.maven.org/maven2/com/clickhouse/clickhouse-jdbc/0.7.2/clickhouse-jdbc-0.7.2-all.jar",
          "jdbc:clickhouse://{host}:{port}/{database}",
          "^jdbc:clickhouse:.*$",
          8123,
          "default",
          "ClickHouse 官方 Fat JAR 驱动（HTTP 8123 端口）"
      ),
      new JdbcDriverPreset(
          "trino",
          "Trino JDBC Driver",
          "trino",
          "OLAP",
          "io.trino.jdbc.TrinoDriver",
          "468",
          "io.trino:trino-jdbc:468",
          "https://repo1.maven.org/maven2/io/trino/trino-jdbc/468/trino-jdbc-468.jar",
          "jdbc:trino://{host}:{port}/{database}",
          "^jdbc:trino:.*$",
          8080,
          "memory/default",
          "Trino 分布式 SQL 查询引擎 JDBC 驱动"
      ),
      new JdbcDriverPreset(
          "sqlite",
          "SQLite JDBC",
          "sqlite",
          "EMBEDDED",
          "org.sqlite.JDBC",
          "3.49.0.0",
          "org.xerial:sqlite-jdbc:3.49.0.0",
          "https://repo1.maven.org/maven2/org/xerial/sqlite-jdbc/3.49.0.0/sqlite-jdbc-3.49.0.0.jar",
          "jdbc:sqlite:{database}",
          "^jdbc:sqlite:.*$",
          null,
          "/data/demo.db",
          "SQLite 轻量级嵌入式数据库驱动"
      ),
      new JdbcDriverPreset(
          "duckdb",
          "DuckDB JDBC",
          "duckdb",
          "EMBEDDED",
          "org.duckdb.DuckDBDriver",
          "1.2.0",
          "org.duckdb:duckdb_jdbc:1.2.0",
          "https://repo1.maven.org/maven2/org/duckdb/duckdb_jdbc/1.2.0/duckdb_jdbc-1.2.0.jar",
          "jdbc:duckdb:{database}",
          "^jdbc:duckdb:.*$",
          null,
          "/data/analytics.duckdb",
          "DuckDB 嵌入式 OLAP 分析引擎（支持直接查询 Parquet/CSV/Iceberg）"
      )
  );

  private JdbcDriverPresetCatalog() {}

  /** Returns the immutable list of built-in JDBC driver presets. */
  public static List<JdbcDriverPreset> list() {
    return PRESETS;
  }
}
