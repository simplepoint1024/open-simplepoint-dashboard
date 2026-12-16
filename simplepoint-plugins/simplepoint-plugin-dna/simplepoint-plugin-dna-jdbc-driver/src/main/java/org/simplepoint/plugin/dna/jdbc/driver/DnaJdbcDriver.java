package org.simplepoint.plugin.dna.jdbc.driver;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import java.util.logging.Logger;

/** Standalone read-only JDBC driver for the DNA federation gateway. */
public final class DnaJdbcDriver implements Driver {

  private static final String DRIVER_NAME = "SimplePoint DNA JDBC Driver";

  private static final int MAJOR_VERSION = 1;

  private static final int MINOR_VERSION = 0;

  static {
    try {
      DriverManager.registerDriver(new DnaJdbcDriver());
    } catch (SQLException ex) {
      throw new ExceptionInInitializerError(ex);
    }
  }

  @Override
  public Connection connect(final String url, final Properties info) throws SQLException {
    if (!acceptsURL(url)) {
      return null;
    }
    DnaJdbcModels.ConnectionConfig config =
        DnaJdbcUrlParser.parse(url, info == null ? new Properties() : info);
    return DnaJdbcConnection.open(config);
  }

  @Override
  public boolean acceptsURL(final String url) {
    return DnaJdbcUrlParser.accepts(url);
  }

  @Override
  public DriverPropertyInfo[] getPropertyInfo(final String url, final Properties info) {
    return new DriverPropertyInfo[] {
      property("user", false, "系统用户邮箱或手机号（使用 token 认证时可省略）"),
      property("password", false, "系统用户密码（使用 token 认证时可省略）"),
      property("token", false, "个人 JDBC 访问令牌（sp_dna_...，推荐用于 BI/自动化任务）"),
      property("oneTimeCode", false, "已配置 MFA 的一次性验证码"),
      property("catalogCode", false, "可选默认数据源目录编码"),
      property("tenantId", false, "可选租户 ID"),
      property("contextId", false, "可选权限上下文 ID"),
      property("schema", false, "可选默认 Schema"),
      property("executionMode", false, "查询模式：FEDERATION（默认）或 NATIVE（单源原生直通）"),
      property("fetchSize", false, "流式分片拉取行数（>0 时启用服务端游标分批传输）"),
      property("allowWrite", false, "是否允许显式受控写入（默认 false 只读）"),
      property("ssl", false, "是否启用 TLS 加密通信（true/false）"),
      property("sslTrustStore", false, "自定义 TLS TrustStore 路径"),
      property("sslTrustStorePassword", false, "自定义 TLS TrustStore 密码"),
      property("autoReconnect", false, "Token 会话断线后是否自动重连（true/false）"),
      property("connectTimeout", false, "TCP 连接超时毫秒数（默认 5000）"),
      property("socketTimeout", false, "Socket 读写超时毫秒数（默认 30000）")
    };
  }

  @Override
  public int getMajorVersion() {
    return MAJOR_VERSION;
  }

  @Override
  public int getMinorVersion() {
    return MINOR_VERSION;
  }

  @Override
  public boolean jdbcCompliant() {
    return false;
  }

  @Override
  public Logger getParentLogger() throws SQLFeatureNotSupportedException {
    throw new SQLFeatureNotSupportedException("DNA JDBC 驱动不提供 JUL Logger");
  }

  static String driverName() {
    return DRIVER_NAME;
  }

  static String driverVersion() {
    return MAJOR_VERSION + "." + MINOR_VERSION;
  }

  private static DriverPropertyInfo property(
      final String name, final boolean required, final String description) {
    DriverPropertyInfo info = new DriverPropertyInfo(name, null);
    info.required = required;
    info.description = description;
    return info;
  }
}
