package org.simplepoint.plugin.dna.jdbc.driver;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.security.KeyStore;
import java.sql.SQLException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

final class DnaJdbcSocketTransport implements AutoCloseable {

  private static final int DEFAULT_PORT = 15432;

  private static final int DEFAULT_CONNECT_TIMEOUT_MS = 5000;

  private static final int DEFAULT_READ_TIMEOUT_MS = 30000;

  private static final Logger LOGGER = Logger.getLogger(DnaJdbcSocketTransport.class.getName());

  private final ObjectMapper objectMapper;

  private final DnaJdbcModels.ConnectionConfig config;

  private final URI baseUri;

  private final String loginSubject;

  private String password;
  private String oneTimeCode;
  private final String accessToken;
  private boolean connectAttempted;

  private final String catalogCode;

  private final String tenantId;

  private final String configuredContextId;

  private final String configuredSchema;

  private final int connectTimeout;
  private final int defaultReadTimeout;
  private final boolean sslEnabled;
  private final boolean autoReconnect;

  private Socket socket;

  private DataInputStream inputStream;

  private DataOutputStream outputStream;

  private String sessionContextId;

  private boolean connected;

  DnaJdbcSocketTransport(final DnaJdbcModels.ConnectionConfig config) throws SQLException {
    this.config = config;
    this.objectMapper =
        new ObjectMapper()
            .findAndRegisterModules()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    this.baseUri = config.baseUri();
    this.loginSubject = config.loginSubject();
    this.password = config.password();
    this.oneTimeCode =
        config.properties() == null ? null : config.properties().getProperty("oneTimeCode");
    this.accessToken = config.accessToken();
    this.catalogCode = config.catalogCode();
    this.tenantId = config.tenantId();
    this.configuredContextId = config.contextId();
    this.configuredSchema = config.schema();
    this.connectTimeout = resolveProperty(config, "connectTimeout", DEFAULT_CONNECT_TIMEOUT_MS);
    this.defaultReadTimeout = resolveProperty(config, "socketTimeout", DEFAULT_READ_TIMEOUT_MS);
    this.sslEnabled = resolveBooleanProperty(config, "ssl", false);
    this.autoReconnect = config.autoReconnect();
    openSocket();
  }

  private void openSocket() throws SQLException {
    try {
      Socket rawSocket = new Socket();
      try {
        rawSocket.setKeepAlive(true);
        rawSocket.setTcpNoDelay(true);
        rawSocket.connect(
            new InetSocketAddress(baseUri.getHost(), resolvePort(baseUri)), connectTimeout);
        if (sslEnabled) {
          SSLSocketFactory sslFactory = createSslSocketFactory(config);
          SSLSocket sslSocket =
              (SSLSocket)
                  sslFactory.createSocket(rawSocket, baseUri.getHost(), resolvePort(baseUri), true);
          sslSocket.startHandshake();
          this.socket = sslSocket;
        } else {
          this.socket = rawSocket;
        }
      } catch (IOException ex) {
        try {
          rawSocket.close();
        } catch (IOException suppressed) {
          ex.addSuppressed(suppressed);
        }
        throw ex;
      }
      this.socket.setSoTimeout(defaultReadTimeout);
      this.inputStream = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
      this.outputStream = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    } catch (IOException ex) {
      throw new SQLException("DNA JDBC Socket 连接失败", "08001", ex);
    }
  }

  private static SSLSocketFactory createSslSocketFactory(
      final DnaJdbcModels.ConnectionConfig config) throws IOException {
    String trustStorePath =
        config.properties() == null ? null : config.properties().getProperty("sslTrustStore");
    if (trustStorePath == null || trustStorePath.isBlank()) {
      return (SSLSocketFactory) SSLSocketFactory.getDefault();
    }
    String trustStorePassword = config.properties().getProperty("sslTrustStorePassword", "");
    String trustStoreType = config.properties().getProperty("sslTrustStoreType", "PKCS12");
    try {
      KeyStore keyStore = KeyStore.getInstance(trustStoreType);
      try (InputStream in = new FileInputStream(trustStorePath.trim())) {
        keyStore.load(in, trustStorePassword.toCharArray());
      }
      TrustManagerFactory tmf =
          TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
      tmf.init(keyStore);
      SSLContext sslContext = SSLContext.getInstance("TLS");
      sslContext.init(null, tmf.getTrustManagers(), null);
      return sslContext.getSocketFactory();
    } catch (Exception ex) {
      throw new IOException("加载自定义 TLS TrustStore 失败: " + ex.getMessage(), ex);
    }
  }

  synchronized DnaJdbcModels.PingResult ping() throws SQLException {
    return ping(0);
  }

  synchronized DnaJdbcModels.PingResult ping(final int timeoutSeconds) throws SQLException {
    if (!connected) {
      if (connectAttempted) {
        throw new SQLException("JDBC authentication already attempted; reconnect", "28000");
      }
      connectAttempted = true;
      try {
        DnaJdbcModels.SocketResponse response =
            sendOnce(
                DnaJdbcModels.SocketRequest.builder("CONNECT")
                    .loginSubject(loginSubject)
                    .password(password)
                    .oneTimeCode(oneTimeCode)
                    .accessToken(accessToken)
                    .catalogCode(catalogCode)
                    .tenantId(tenantId)
                    .contextId(configuredContextId)
                    .schema(configuredSchema)
                    .build());
        DnaJdbcModels.PingResult result = requireSuccess(response).pingResult();
        this.connected = true;
        if (result != null && result.contextId() != null && !result.contextId().isBlank()) {
          this.sessionContextId = result.contextId();
        }
        return result;
      } finally {
        password = null;
        oneTimeCode = null;
      }
    }
    int previousTimeout = defaultReadTimeout;
    boolean changed = false;
    if (timeoutSeconds > 0) {
      try {
        previousTimeout = socket.getSoTimeout();
        socket.setSoTimeout(timeoutSeconds * 1000);
        changed = true;
      } catch (IOException ex) {
        throw new SQLException("设置 ping 超时失败", "08006", ex);
      }
    }
    try {
      DnaJdbcModels.SocketResponse response =
          sendIdempotent(
              DnaJdbcModels.SocketRequest.builder("PING").contextId(sessionContextId).build());
      DnaJdbcModels.PingResult result = requireSuccess(response).pingResult();
      if (result != null && result.contextId() != null && !result.contextId().isBlank()) {
        this.sessionContextId = result.contextId();
      }
      return result;
    } finally {
      if (changed) {
        try {
          socket.setSoTimeout(previousTimeout);
        } catch (IOException ignored) {
          // Ignore restore failure on broken socket.
        }
      }
    }
  }

  DnaJdbcModels.TabularResult catalogs() throws SQLException {
    return requireSuccess(
            sendIdempotent(
                DnaJdbcModels.SocketRequest.builder("CATALOGS")
                    .contextId(sessionContextId)
                    .build()))
        .tabularResult();
  }

  DnaJdbcModels.TabularResult schemas(final String catalogPattern, final String schemaPattern)
      throws SQLException {
    return requireSuccess(
            sendIdempotent(
                DnaJdbcModels.SocketRequest.builder("SCHEMAS")
                    .contextId(sessionContextId)
                    .catalogPattern(catalogPattern)
                    .schemaPattern(schemaPattern)
                    .build()))
        .tabularResult();
  }

  DnaJdbcModels.TabularResult tableTypes() throws SQLException {
    return requireSuccess(
            sendIdempotent(
                DnaJdbcModels.SocketRequest.builder("TABLE_TYPES")
                    .contextId(sessionContextId)
                    .build()))
        .tabularResult();
  }

  DnaJdbcModels.TabularResult tables(
      final String catalogPattern,
      final String schemaPattern,
      final String tablePattern,
      final List<String> types)
      throws SQLException {
    return requireSuccess(
            sendIdempotent(
                DnaJdbcModels.SocketRequest.builder("TABLES")
                    .contextId(sessionContextId)
                    .catalogPattern(catalogPattern)
                    .schemaPattern(schemaPattern)
                    .tablePattern(tablePattern)
                    .types(types)
                    .build()))
        .tabularResult();
  }

  DnaJdbcModels.TabularResult columns(
      final String catalogPattern,
      final String schemaPattern,
      final String tablePattern,
      final String columnPattern)
      throws SQLException {
    return requireSuccess(
            sendIdempotent(
                DnaJdbcModels.SocketRequest.builder("COLUMNS")
                    .contextId(sessionContextId)
                    .catalogPattern(catalogPattern)
                    .schemaPattern(schemaPattern)
                    .tablePattern(tablePattern)
                    .columnPattern(columnPattern)
                    .build()))
        .tabularResult();
  }

  DnaJdbcModels.TabularResult primaryKeys(
      final String catalog, final String schema, final String table) throws SQLException {
    return requireSuccess(
            sendIdempotent(
                DnaJdbcModels.SocketRequest.builder("PRIMARY_KEYS")
                    .contextId(sessionContextId)
                    .catalogPattern(catalog)
                    .schemaPattern(schema)
                    .tablePattern(table)
                    .build()))
        .tabularResult();
  }

  DnaJdbcModels.TabularResult indexInfo(
      final String catalog,
      final String schema,
      final String table,
      final boolean unique,
      final boolean approximate)
      throws SQLException {
    return requireSuccess(
            sendIdempotent(
                DnaJdbcModels.SocketRequest.builder("INDEX_INFO")
                    .contextId(sessionContextId)
                    .catalogPattern(catalog)
                    .schemaPattern(schema)
                    .tablePattern(table)
                    .unique(unique)
                    .approximate(approximate)
                    .build()))
        .tabularResult();
  }

  DnaJdbcModels.TabularResult importedKeys(
      final String catalog, final String schema, final String table) throws SQLException {
    return requireSuccess(
            sendIdempotent(
                DnaJdbcModels.SocketRequest.builder("IMPORTED_KEYS")
                    .contextId(sessionContextId)
                    .catalogPattern(catalog)
                    .schemaPattern(schema)
                    .tablePattern(table)
                    .build()))
        .tabularResult();
  }

  DnaJdbcModels.TabularResult exportedKeys(
      final String catalog, final String schema, final String table) throws SQLException {
    return requireSuccess(
            sendIdempotent(
                DnaJdbcModels.SocketRequest.builder("EXPORTED_KEYS")
                    .contextId(sessionContextId)
                    .catalogPattern(catalog)
                    .schemaPattern(schema)
                    .tablePattern(table)
                    .build()))
        .tabularResult();
  }

  DnaJdbcModels.TabularResult typeInfo() throws SQLException {
    return requireSuccess(
            sendIdempotent(
                DnaJdbcModels.SocketRequest.builder("TYPE_INFO")
                    .contextId(sessionContextId)
                    .build()))
        .tabularResult();
  }

  DnaJdbcModels.QueryResult query(
      final String catalogCode,
      final String sql,
      final String defaultSchema,
      final List<Object> parameters,
      final Integer maxRows,
      final String executionMode,
      final String executionId)
      throws SQLException {
    return requireSuccess(
            send(
                DnaJdbcModels.SocketRequest.builder("QUERY")
                    .catalogCode(catalogCode)
                    .contextId(sessionContextId)
                    .sql(sql)
                    .defaultSchema(defaultSchema)
                    .parameters(parameters)
                    .maxRows(maxRows)
                    .executionMode(executionMode)
                    .executionId(executionId)
                    .build()))
        .queryResult();
  }

  DnaJdbcModels.CursorPage queryOpen(
      final String catalogCode,
      final String sql,
      final String defaultSchema,
      final List<Object> parameters,
      final Integer maxRows,
      final String executionMode,
      final String executionId,
      final int fetchSize)
      throws SQLException {
    DnaJdbcModels.SocketResponse resp =
        requireSuccess(
            send(
                DnaJdbcModels.SocketRequest.builder("QUERY_OPEN")
                    .catalogCode(catalogCode)
                    .contextId(sessionContextId)
                    .sql(sql)
                    .defaultSchema(defaultSchema)
                    .parameters(parameters)
                    .maxRows(maxRows)
                    .executionMode(executionMode)
                    .executionId(executionId)
                    .fetchSize(fetchSize)
                    .build()));
    return new DnaJdbcModels.CursorPage(
        resp.queryResult(), resp.cursorId(), Boolean.TRUE.equals(resp.hasMore()));
  }

  DnaJdbcModels.CursorPage queryFetch(final String cursorId, final int fetchSize)
      throws SQLException {
    DnaJdbcModels.SocketResponse resp =
        requireSuccess(
            send(
                DnaJdbcModels.SocketRequest.builder("QUERY_FETCH")
                    .contextId(sessionContextId)
                    .cursorId(cursorId)
                    .fetchSize(fetchSize)
                    .build()));
    return new DnaJdbcModels.CursorPage(
        resp.queryResult(), resp.cursorId(), Boolean.TRUE.equals(resp.hasMore()));
  }

  void queryClose(final String cursorId) throws SQLException {
    if (cursorId == null || cursorId.isBlank()) {
      return;
    }
    try {
      send(
          DnaJdbcModels.SocketRequest.builder("QUERY_CLOSE")
              .contextId(sessionContextId)
              .cursorId(cursorId)
              .build());
    } catch (SQLException ignored) {
      // Best-effort cursor cleanup.
    }
  }

  /**
   * Sends an out-of-band CANCEL request over a short-lived control socket so it can interrupt an
   * active blocking query running on the primary socket.
   */
  void cancelExecution(final String executionId) throws SQLException {
    if (executionId == null || executionId.isBlank()) {
      return;
    }
    boolean hasToken = accessToken != null && !accessToken.isBlank();
    boolean hasPasswordCreds =
        config.loginSubject() != null
            && !config.loginSubject().isBlank()
            && config.password() != null
            && !config.password().isBlank();
    if (!hasToken && !hasPasswordCreds) {
      return;
    }
    try (DnaJdbcSocketTransport control = new DnaJdbcSocketTransport(config)) {
      control.ping();
      control.sendOnce(
          DnaJdbcModels.SocketRequest.builder("CANCEL")
              .contextId(control.sessionContextId)
              .executionId(executionId)
              .build());
    } catch (SQLException ex) {
      LOGGER.log(Level.FINE, "Out-of-band DNA JDBC cancel failed for " + executionId, ex);
      throw ex;
    }
  }

  DnaJdbcModels.UpdateResult executeUpdate(
      final String catalogCode,
      final String sql,
      final String defaultSchema,
      final List<Object> parameters,
      final String executionMode,
      final String executionId)
      throws SQLException {
    return requireSuccess(
            send(
                DnaJdbcModels.SocketRequest.builder("EXECUTE_UPDATE")
                    .catalogCode(catalogCode)
                    .contextId(sessionContextId)
                    .sql(sql)
                    .defaultSchema(defaultSchema)
                    .parameters(parameters)
                    .executionMode(executionMode)
                    .executionId(executionId)
                    .build()))
        .updateResult();
  }

  DnaJdbcModels.UpdateResult executeDdl(
      final String catalogCode,
      final String sql,
      final String defaultSchema,
      final List<Object> parameters,
      final String executionMode,
      final String executionId)
      throws SQLException {
    return requireSuccess(
            send(
                DnaJdbcModels.SocketRequest.builder("EXECUTE_DDL")
                    .catalogCode(catalogCode)
                    .contextId(sessionContextId)
                    .sql(sql)
                    .defaultSchema(defaultSchema)
                    .parameters(parameters)
                    .executionMode(executionMode)
                    .executionId(executionId)
                    .build()))
        .updateResult();
  }

  void flushCache() throws SQLException {
    requireSuccess(
        send(
            DnaJdbcModels.SocketRequest.builder("FLUSH_CACHE")
                .contextId(sessionContextId)
                .build()));
  }

  List<DnaJdbcModels.SocketResponse> batch(final List<DnaJdbcModels.SocketRequest> requests)
      throws SQLException {
    DnaJdbcModels.SocketResponse response =
        requireSuccess(
            send(
                DnaJdbcModels.SocketRequest.builder("BATCH")
                    .contextId(sessionContextId)
                    .batch(requests)
                    .build()));
    return response.batchResults() != null ? response.batchResults() : List.of();
  }

  String catalogCode() {
    return catalogCode;
  }

  String loginSubject() {
    return loginSubject;
  }

  synchronized void setSocketTimeout(final int timeoutMs) throws SQLException {
    try {
      socket.setSoTimeout(timeoutMs > 0 ? timeoutMs : defaultReadTimeout);
    } catch (IOException ex) {
      throw new SQLException("设置 socket 超时失败", "HY000", ex);
    }
  }

  @Override
  public synchronized void close() throws SQLException {
    try {
      if (socket != null && !socket.isClosed()) {
        try {
          sendOnce(DnaJdbcModels.SocketRequest.builder("CLOSE").contextId(sessionContextId).build());
        } catch (SQLException ex) {
          LOGGER.log(
              Level.FINE, "Ignoring DNA JDBC Socket CLOSE handshake failure during shutdown", ex);
        }
      }
    } finally {
      try {
        if (socket != null) {
          socket.close();
        }
      } catch (IOException ex) {
        throw new SQLException("关闭 DNA JDBC Socket 失败", ex);
      }
    }
  }

  private synchronized DnaJdbcModels.SocketResponse sendIdempotent(
      final DnaJdbcModels.SocketRequest request) throws SQLException {
    try {
      return sendOnce(request);
    } catch (SQLException ex) {
      if (autoReconnect
          && accessToken != null
          && !accessToken.isBlank()
          && "08006".equals(ex.getSQLState())) {
        reconnectTokenSession();
        return sendOnce(request);
      }
      throw ex;
    }
  }

  private void reconnectTokenSession() throws SQLException {
    try {
      if (socket != null) {
        socket.close();
      }
    } catch (IOException ignored) {
      // ignore close failure
    }
    connected = false;
    connectAttempted = false;
    openSocket();
    ping();
  }

  private synchronized DnaJdbcModels.SocketResponse send(final DnaJdbcModels.SocketRequest request)
      throws SQLException {
    return sendOnce(request);
  }

  private DnaJdbcModels.SocketResponse sendOnce(final DnaJdbcModels.SocketRequest request)
      throws SQLException {
    try {
      byte[] payload = objectMapper.writeValueAsBytes(request);
      outputStream.writeInt(payload.length);
      outputStream.write(payload);
      outputStream.flush();
      int length = inputStream.readInt();
      if (length < 0) {
        throw new SQLException("DNA JDBC Socket 响应长度不合法", "08006");
      }
      byte[] responseBytes = inputStream.readNBytes(length);
      if (responseBytes.length != length) {
        throw new SQLException(
            "DNA JDBC Socket 响应已中断 (期望 " + length + " 字节, 实际 " + responseBytes.length + " 字节)",
            "08006");
      }
      return objectMapper.readValue(responseBytes, DnaJdbcModels.SocketResponse.class);
    } catch (java.net.SocketTimeoutException ex) {
      throw new SQLException("DNA JDBC Socket 通信超时", "08006", ex);
    } catch (IOException ex) {
      throw new SQLException("DNA JDBC Socket 通信失败: " + ex.getMessage(), "08006", ex);
    }
  }

  private static DnaJdbcModels.SocketResponse requireSuccess(
      final DnaJdbcModels.SocketResponse response) throws SQLException {
    if (response == null || !Boolean.TRUE.equals(response.success())) {
      throw new SQLException(
          response == null ? "DNA JDBC Socket 返回空响应" : response.errorMessage(),
          response != null
                  && response.sqlState() != null
                  && response.sqlState().matches("[A-Z0-9]{5}")
              ? response.sqlState()
              : "HY000");
    }
    return response;
  }

  private static int resolvePort(final URI uri) {
    return uri.getPort() > 0 ? uri.getPort() : DEFAULT_PORT;
  }

  private static int resolveProperty(
      final DnaJdbcModels.ConnectionConfig config, final String key, final int defaultValue) {
    if (config.properties() == null) {
      return defaultValue;
    }
    String value = config.properties().getProperty(key);
    if (value == null || value.isBlank()) {
      return defaultValue;
    }
    try {
      int parsed = Integer.parseInt(value.trim());
      return parsed > 0 ? parsed : defaultValue;
    } catch (NumberFormatException ex) {
      return defaultValue;
    }
  }

  private static boolean resolveBooleanProperty(
      final DnaJdbcModels.ConnectionConfig config, final String key, final boolean defaultValue) {
    if (config.properties() == null) {
      return defaultValue;
    }
    String value = config.properties().getProperty(key);
    if (value == null || value.isBlank()) {
      return defaultValue;
    }
    return "true".equalsIgnoreCase(value.trim());
  }
}
