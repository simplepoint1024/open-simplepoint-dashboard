package org.simplepoint.plugin.dna.federation.service.support;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.security.KeyStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;
import org.simplepoint.data.calcite.core.query.ActiveSqlStatementRegistry;
import org.simplepoint.data.calcite.core.query.SqlDiagnostic;
import org.simplepoint.data.calcite.core.query.SqlDiagnosticCarrier;
import org.simplepoint.plugin.dna.federation.api.error.FederationSqlWriteException;
import org.simplepoint.plugin.dna.federation.api.service.FederationJdbcDriverService;
import org.simplepoint.plugin.dna.federation.api.vo.FederationJdbcDriverModels;
import org.simplepoint.plugin.dna.federation.api.vo.FederationQueryModels;
import org.simplepoint.plugin.dna.federation.service.impl.FederationActiveQueryRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/** Dedicated TCP socket server used by the DNA JDBC driver. */
@Component
public class FederationJdbcSocketServer implements DisposableBean {

  private static final Logger LOGGER = LoggerFactory.getLogger(FederationJdbcSocketServer.class);

  private static final int MAX_FRAME_SIZE = 32 * 1024 * 1024;
  private static final int MAX_CURSORS_PER_CONNECTION = 32;
  private static final int DEFAULT_FETCH_SIZE = 500;

  private final FederationJdbcDriverService driverService;

  private final FederationActiveQueryRegistry activeQueryRegistry;

  private final ObjectMapper objectMapper;

  private final ExecutorService acceptExecutor;

  private final ExecutorService connectionExecutor;

  private final AtomicBoolean started;

  @Value("${simplepoint.dna.jdbc.socket.enabled:true}")
  private boolean enabled;

  @Value("${simplepoint.dna.jdbc.socket.host:0.0.0.0}")
  private String host;

  @Value("${simplepoint.dna.jdbc.socket.port:15432}")
  private int port;

  @Value("${simplepoint.dna.jdbc.socket.backlog:50}")
  private int backlog;

  @Value("${simplepoint.dna.jdbc.socket.max-connections:200}")
  private int maxConnections;

  @Value("${simplepoint.dna.jdbc.socket.idle-timeout:300000}")
  private int idleTimeoutMs;

  @Value("${simplepoint.dna.jdbc.socket.ssl.enabled:false}")
  private boolean sslEnabled;

  @Value("${simplepoint.dna.jdbc.socket.ssl.key-store:}")
  private String sslKeyStore;

  @Value("${simplepoint.dna.jdbc.socket.ssl.key-store-password:}")
  private String sslKeyStorePassword;

  @Value("${simplepoint.dna.jdbc.socket.ssl.key-store-type:PKCS12}")
  private String sslKeyStoreType;

  @Value("${simplepoint.dna.jdbc.socket.max-concurrent-queries:50}")
  private int maxConcurrentQueries;

  private volatile Semaphore querySemaphore;

  private volatile boolean running;

  private volatile ServerSocket serverSocket;

  /**
   * Creates the JDBC socket server bound to the DNA JDBC driver service facade.
   */
  public FederationJdbcSocketServer(final FederationJdbcDriverService driverService) {
    this(driverService, null);
  }

  /**
   * Creates the JDBC socket server with active query cancellation support.
   */
  @Autowired
  public FederationJdbcSocketServer(
      final FederationJdbcDriverService driverService,
      final FederationActiveQueryRegistry activeQueryRegistry) {
    this.driverService = driverService;
    this.activeQueryRegistry = activeQueryRegistry;
    this.objectMapper =
        new ObjectMapper()
            .findAndRegisterModules()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    this.acceptExecutor =
        Executors.newSingleThreadExecutor(
            runnable -> {
              Thread thread = new Thread(runnable, "dna-jdbc-socket-accept");
              thread.setDaemon(true);
              return thread;
            });
    this.connectionExecutor =
        new ThreadPoolExecutor(
            4,
            200,
            60L,
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(64),
            runnable -> {
              Thread thread = new Thread(runnable, "dna-jdbc-socket-client");
              thread.setDaemon(true);
              return thread;
            },
            new ThreadPoolExecutor.AbortPolicy());
    this.started = new AtomicBoolean(false);
  }

  /** Returns whether the DNA JDBC socket listener is enabled. */
  public boolean isEnabled() {
    return enabled;
  }

  /** Returns the configured TCP listen port. */
  public int getPort() {
    return port;
  }

  /** Returns whether TLS is enabled for DNA JDBC socket connections. */
  public boolean isSslEnabled() {
    return sslEnabled;
  }

  /** Starts the JDBC socket listener after the DNA application is ready. */
  @EventListener(ApplicationReadyEvent.class)
  public void start() {
    if (!enabled || !started.compareAndSet(false, true)) {
      return;
    }
    this.querySemaphore = new Semaphore(maxConcurrentQueries, true);
    if (connectionExecutor instanceof ThreadPoolExecutor pool) {
      pool.setMaximumPoolSize(maxConnections);
    }
    try {
      ServerSocket socket = createServerSocket();
      socket.bind(new InetSocketAddress(host, port), backlog);
      this.serverSocket = socket;
      this.running = true;
      this.acceptExecutor.execute(this::acceptLoop);
      LOGGER.info("DNA JDBC socket server listening on {}:{} (TLS={})", host, port, sslEnabled);
    } catch (IOException ex) {
      this.started.set(false);
      throw new IllegalStateException("启动 DNA JDBC Socket 服务失败", ex);
    }
  }

  private ServerSocket createServerSocket() throws IOException {
    if (!sslEnabled) {
      return new ServerSocket();
    }
    if (sslKeyStore == null || sslKeyStore.isBlank()) {
      throw new IllegalStateException(
          "SSL enabled but simplepoint.dna.jdbc.socket.ssl.key-store is not configured");
    }
    try {
      KeyStore keyStore = KeyStore.getInstance(sslKeyStoreType);
      Resource resource = new DefaultResourceLoader().getResource(sslKeyStore);
      char[] passwordChars =
          sslKeyStorePassword == null ? new char[0] : sslKeyStorePassword.toCharArray();
      try (InputStream stream = resource.getInputStream()) {
        keyStore.load(stream, passwordChars);
      }
      KeyManagerFactory keyManagerFactory =
          KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
      keyManagerFactory.init(keyStore, passwordChars);
      SSLContext sslContext = SSLContext.getInstance("TLS");
      sslContext.init(keyManagerFactory.getKeyManagers(), null, null);
      SSLServerSocketFactory factory = sslContext.getServerSocketFactory();
      SSLServerSocket sslSocket = (SSLServerSocket) factory.createServerSocket();
      sslSocket.setNeedClientAuth(false);
      return sslSocket;
    } catch (Exception ex) {
      throw new IOException("Failed to create SSL server socket", ex);
    }
  }

  private void acceptLoop() {
    while (running) {
      try {
        Socket socket = serverSocket.accept();
        try {
          connectionExecutor.execute(() -> handleConnection(socket));
        } catch (RejectedExecutionException ex) {
          LOGGER.warn("DNA JDBC Socket 连接池已满，拒绝新连接");
          closeQuietly(socket);
        }
      } catch (SocketException ex) {
        if (running) {
          LOGGER.error("DNA JDBC Socket accept 失败", ex);
        }
        return;
      } catch (IOException ex) {
        LOGGER.error("DNA JDBC Socket accept 失败", ex);
      }
    }
  }

  private void handleConnection(final Socket socket) {
    try (Socket client = socket;
        DataInputStream inputStream =
            new DataInputStream(new BufferedInputStream(client.getInputStream()));
        DataOutputStream outputStream =
            new DataOutputStream(new BufferedOutputStream(client.getOutputStream()))) {
      client.setSoTimeout(idleTimeoutMs);
      ConnectionSession session = null;
      try {
        while (running && !client.isClosed()) {
          SocketRequest request = readRequest(inputStream);
          if (request == null) {
            return;
          }
          SocketResponse response;
          try {
            long startNanos = System.nanoTime();
            RequestOutcome outcome = handleRequest(session, request);
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
            if (LOGGER.isDebugEnabled()) {
              LOGGER.debug("DNA JDBC Socket [{}] completed in {}ms", request.action(), elapsedMs);
            }
            closeReplacedSession(session, outcome.session());
            session = outcome.session();
            response = outcome.response();
          } catch (AccessDeniedException | IllegalArgumentException | IllegalStateException ex) {
            response = SocketResponse.error(ex);
          } catch (RuntimeException ex) {
            LOGGER.warn("DNA JDBC Socket request failed: {}", rootMessage(ex));
            response = SocketResponse.error(ex);
          }
          writeResponse(outputStream, response);
          if ("CLOSE".equalsIgnoreCase(request.action())) {
            return;
          }
        }
      } finally {
        closeSession(session);
      }
    } catch (IOException ex) {
      LOGGER.debug("DNA JDBC Socket connection closed: {}", rootMessage(ex));
    }
  }

  private RequestOutcome handleRequest(
      final ConnectionSession session, final SocketRequest request) {
    String action = normalizeAction(request.action());
    if ("CONNECT".equals(action)) {
      FederationJdbcDriverModels.DriverRequest driverRequest =
          new FederationJdbcDriverModels.DriverRequest(
              request.loginSubject(),
              request.password(),
              request.catalogCode(),
              request.tenantId(),
              request.contextId(),
              request.oneTimeCode(),
              request.accessToken());
      FederationJdbcDriverService.DriverSession driverSession =
          driverService.openSession(driverRequest);
      try {
        FederationJdbcDriverModels.PingResult pingResult =
            driverService.ping(driverSession, request.contextId());
        String ownerId =
            pingResult.userId() != null && !pingResult.userId().isBlank()
                ? pingResult.userId()
                : pingResult.loginSubject();
        ConnectionSession nextSession =
            new ConnectionSession(
                driverSession,
                pingResult.contextId(),
                ownerId,
                new ConcurrentHashMap<>());
        return new RequestOutcome(nextSession, SocketResponse.ping(pingResult));
      } catch (RuntimeException failure) {
        try {
          driverSession.close();
        } catch (RuntimeException cleanup) {
          failure.addSuppressed(cleanup);
        }
        throw failure;
      }
    }
    ConnectionSession requiredSession = requireSession(session);
    String contextId = resolveContextId(requiredSession, request.contextId());
    return switch (action) {
      case "PING" -> {
        FederationJdbcDriverModels.PingResult pingResult =
            driverService.ping(requiredSession.driverSession(), contextId);
        yield new RequestOutcome(
            requiredSession.withContextId(pingResult.contextId()), SocketResponse.ping(pingResult));
      }
      case "CATALOGS" ->
          new RequestOutcome(
              requiredSession,
              SocketResponse.tabular(
                  driverService.catalogs(requiredSession.driverSession(), contextId)));
      case "SCHEMAS" ->
          new RequestOutcome(
              requiredSession,
              SocketResponse.tabular(
                  driverService.schemas(
                      requiredSession.driverSession(),
                      contextId,
                      request.catalogPattern(),
                      request.schemaPattern())));
      case "TABLE_TYPES" ->
          new RequestOutcome(
              requiredSession,
              SocketResponse.tabular(
                  driverService.tableTypes(requiredSession.driverSession(), contextId)));
      case "TABLES" ->
          new RequestOutcome(
              requiredSession,
              SocketResponse.tabular(
                  driverService.tables(
                      requiredSession.driverSession(),
                      contextId,
                      request.catalogPattern(),
                      request.schemaPattern(),
                      request.tablePattern(),
                      request.types())));
      case "COLUMNS" ->
          new RequestOutcome(
              requiredSession,
              SocketResponse.tabular(
                  driverService.columns(
                      requiredSession.driverSession(),
                      contextId,
                      request.catalogPattern(),
                      request.schemaPattern(),
                      request.tablePattern(),
                      request.columnPattern())));
      case "PRIMARY_KEYS" ->
          new RequestOutcome(
              requiredSession,
              SocketResponse.tabular(
                  driverService.primaryKeys(
                      requiredSession.driverSession(),
                      contextId,
                      request.catalogPattern(),
                      request.schemaPattern(),
                      request.tablePattern())));
      case "INDEX_INFO" ->
          new RequestOutcome(
              requiredSession,
              SocketResponse.tabular(
                  driverService.indexInfo(
                      requiredSession.driverSession(),
                      contextId,
                      request.catalogPattern(),
                      request.schemaPattern(),
                      request.tablePattern(),
                      Boolean.TRUE.equals(request.unique()),
                      !Boolean.FALSE.equals(request.approximate()))));
      case "IMPORTED_KEYS" ->
          new RequestOutcome(
              requiredSession,
              SocketResponse.tabular(
                  driverService.importedKeys(
                      requiredSession.driverSession(),
                      contextId,
                      request.catalogPattern(),
                      request.schemaPattern(),
                      request.tablePattern())));
      case "EXPORTED_KEYS" ->
          new RequestOutcome(
              requiredSession,
              SocketResponse.tabular(
                  driverService.exportedKeys(
                      requiredSession.driverSession(),
                      contextId,
                      request.catalogPattern(),
                      request.schemaPattern(),
                      request.tablePattern())));
      case "TYPE_INFO" ->
          new RequestOutcome(
              requiredSession,
              SocketResponse.tabular(
                  driverService.typeInfo(requiredSession.driverSession(), contextId)));
      case "QUERY" ->
          acquireAndExecute(
              () ->
                  new RequestOutcome(
                      requiredSession,
                      SocketResponse.query(
                          driverService.query(
                              requiredSession.driverSession(),
                              contextId,
                              new FederationJdbcDriverModels.QueryRequest(
                                  request.sql(),
                                  request.defaultSchema(),
                                  request.catalogCode(),
                                  request.parameters(),
                                  request.maxRows(),
                                  parseExecutionMode(request.executionMode()),
                                  request.executionId())))));
      case "QUERY_OPEN" ->
          acquireAndExecute(
              () -> {
                FederationQueryModels.SqlQueryResult full =
                    driverService.query(
                        requiredSession.driverSession(),
                        contextId,
                        new FederationJdbcDriverModels.QueryRequest(
                            request.sql(),
                            request.defaultSchema(),
                            request.catalogCode(),
                            request.parameters(),
                            request.maxRows(),
                            parseExecutionMode(request.executionMode()),
                            request.executionId()));
                int chunkSize =
                    request.fetchSize() != null && request.fetchSize() > 0
                        ? Math.min(request.fetchSize(), 10_000)
                        : DEFAULT_FETCH_SIZE;
                List<List<Object>> allRows = full.rows();
                int end = Math.min(chunkSize, allRows.size());
                List<List<Object>> firstBatch = allRows.subList(0, end);
                boolean hasMore = end < allRows.size();
                String cursorId = null;
                if (hasMore) {
                  if (requiredSession.cursors().size() >= MAX_CURSORS_PER_CONNECTION) {
                    requiredSession.cursors().clear();
                  }
                  cursorId = UUID.randomUUID().toString();
                  requiredSession.cursors().put(cursorId, new CursorState(allRows, end));
                }
                FederationQueryModels.SqlQueryResult page =
                    new FederationQueryModels.SqlQueryResult(
                        full.catalogCode(),
                        full.policyCode(),
                        full.maxRows(),
                        full.timeoutMs(),
                        full.allowCrossSourceJoin(),
                        full.crossSourceJoin(),
                        full.dataSources(),
                        full.columns(),
                        firstBatch,
                        full.truncated(),
                        firstBatch.size(),
                        full.executionTimeMs(),
                        full.planText(),
                        full.pushedSqls(),
                        full.pushdownSummary(),
                        full.schemaCacheHit(),
                        full.schemaAssemblyTimeMs(),
                        full.mountedDataSourceCount(),
                        full.pushedDownOperators(),
                        full.platformJoin());
                return new RequestOutcome(
                    requiredSession, SocketResponse.cursorPage(page, cursorId, hasMore));
              });
      case "QUERY_FETCH" -> {
        String cursorId = request.cursorId();
        if (cursorId == null || cursorId.isBlank()) {
          throw new IllegalArgumentException("QUERY_FETCH 缺少 cursorId");
        }
        CursorState cursor = requiredSession.cursors().get(cursorId);
        if (cursor == null) {
          yield new RequestOutcome(requiredSession, SocketResponse.cursorPage(null, null, false));
        }
        int chunkSize =
            request.fetchSize() != null && request.fetchSize() > 0
                ? Math.min(request.fetchSize(), 10_000)
                : DEFAULT_FETCH_SIZE;
        List<List<Object>> batch = cursor.nextBatch(chunkSize);
        boolean hasMore = cursor.hasMore();
        if (!hasMore) {
          requiredSession.cursors().remove(cursorId);
        }
        FederationQueryModels.SqlQueryResult slice =
            new FederationQueryModels.SqlQueryResult(
                null,
                null,
                chunkSize,
                0,
                false,
                false,
                List.of(),
                List.of(),
                batch,
                false,
                batch.size(),
                0L,
                "",
                List.of(),
                "");
        yield new RequestOutcome(
            requiredSession, SocketResponse.cursorPage(slice, hasMore ? cursorId : null, hasMore));
      }
      case "QUERY_CLOSE" -> {
        if (request.cursorId() != null) {
          requiredSession.cursors().remove(request.cursorId());
        }
        yield new RequestOutcome(requiredSession, SocketResponse.ok());
      }
      case "CANCEL" -> {
        String execId = request.executionId();
        if (execId != null && !execId.isBlank()) {
          if (activeQueryRegistry != null) {
            activeQueryRegistry.cancelForOwner(execId, requiredSession.loginSubject());
          } else {
            ActiveSqlStatementRegistry.cancel(execId);
          }
        }
        yield new RequestOutcome(requiredSession, SocketResponse.ok());
      }
      case "EXECUTE_UPDATE" ->
          acquireAndExecute(
              () ->
                  new RequestOutcome(
                      requiredSession,
                      SocketResponse.update(
                          driverService.executeUpdate(
                              requiredSession.driverSession(),
                              contextId,
                              new FederationJdbcDriverModels.QueryRequest(
                                  request.sql(),
                                  request.defaultSchema(),
                                  request.catalogCode(),
                                  request.parameters(),
                                  null,
                                  parseExecutionMode(request.executionMode()),
                                  request.executionId())))));
      case "EXECUTE_DDL" ->
          acquireAndExecute(
              () ->
                  new RequestOutcome(
                      requiredSession,
                      SocketResponse.update(
                          driverService.executeDdl(
                              requiredSession.driverSession(),
                              contextId,
                              new FederationJdbcDriverModels.QueryRequest(
                                  request.sql(),
                                  request.defaultSchema(),
                                  request.catalogCode(),
                                  request.parameters(),
                                  null,
                                  parseExecutionMode(request.executionMode()),
                                  request.executionId())))));
      case "CLOSE" -> new RequestOutcome(requiredSession, SocketResponse.ok());
      case "FLUSH_CACHE" -> {
        driverService.flushCache(requiredSession.driverSession());
        yield new RequestOutcome(requiredSession, SocketResponse.ok());
      }
      case "BATCH" -> {
        List<SocketRequest> batchRequests = request.batch();
        if (batchRequests == null || batchRequests.isEmpty()) {
          yield new RequestOutcome(requiredSession, SocketResponse.batch(List.of()));
        }
        List<SocketResponse> batchResults = new java.util.ArrayList<>();
        ConnectionSession currentSession = requiredSession;
        for (SocketRequest subRequest : batchRequests) {
          try {
            RequestOutcome subOutcome = handleRequest(currentSession, subRequest);
            currentSession = subOutcome.session();
            batchResults.add(subOutcome.response());
          } catch (Exception ex) {
            batchResults.add(SocketResponse.error(ex));
          }
        }
        yield new RequestOutcome(currentSession, SocketResponse.batch(batchResults));
      }
      default -> throw new IllegalArgumentException("不支持的 DNA JDBC Socket 操作: " + action);
    };
  }

  /**
   * Acquires a query permit from the concurrency semaphore, executes the action, and releases the
   * permit. Rejects immediately when the pool is exhausted to prevent queue buildup under heavy
   * load.
   */
  private RequestOutcome acquireAndExecute(final QueryAction action) {
    Semaphore sem = querySemaphore;
    if (sem != null && !sem.tryAcquire()) {
      throw new IllegalStateException("服务器查询并发数已达上限，请稍后重试");
    }
    try {
      return action.execute();
    } finally {
      if (sem != null) {
        sem.release();
      }
    }
  }

  @FunctionalInterface
  private interface QueryAction {
    RequestOutcome execute();
  }

  private SocketRequest readRequest(final DataInputStream inputStream) throws IOException {
    int length;
    try {
      length = inputStream.readInt();
    } catch (EOFException ex) {
      return null;
    }
    if (length <= 0 || length > MAX_FRAME_SIZE) {
      throw new IOException("DNA JDBC Socket 请求长度不合法: " + length);
    }
    byte[] payload = inputStream.readNBytes(length);
    if (payload.length != length) {
      throw new EOFException("DNA JDBC Socket 请求已中断");
    }
    return objectMapper.readValue(payload, SocketRequest.class);
  }

  private void writeResponse(final DataOutputStream outputStream, final SocketResponse response)
      throws IOException {
    byte[] payload = objectMapper.writeValueAsBytes(response);
    outputStream.writeInt(payload.length);
    outputStream.write(payload);
    outputStream.flush();
  }

  private static String normalizeAction(final String action) {
    if (action == null || action.isBlank()) {
      throw new IllegalArgumentException("DNA JDBC Socket 请求缺少 action");
    }
    return action.trim().toUpperCase(java.util.Locale.ROOT);
  }

  private static ConnectionSession requireSession(final ConnectionSession session) {
    if (session == null) {
      throw new IllegalStateException("DNA JDBC Socket 连接尚未认证，请先发送 CONNECT");
    }
    return session;
  }

  private static String resolveContextId(
      final ConnectionSession session, final String requestContextId) {
    return requestContextId == null || requestContextId.isBlank()
        ? session.contextId()
        : requestContextId;
  }

  private void closeReplacedSession(
      final ConnectionSession previous, final ConnectionSession next) {
    if (previous == null) {
      return;
    }
    if (next != null && previous.driverSession() == next.driverSession()) {
      return;
    }
    closeSession(previous);
  }

  private void closeSession(final ConnectionSession session) {
    if (session == null) {
      return;
    }
    try {
      session.cursors().clear();
      session.driverSession().close();
    } catch (RuntimeException ex) {
      LOGGER.debug("DNA JDBC Socket session cleanup failed: {}", rootMessage(ex));
    }
  }

  private static FederationQueryModels.SqlExecutionMode parseExecutionMode(final String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return FederationQueryModels.SqlExecutionMode.valueOf(
          value.trim().toUpperCase(java.util.Locale.ROOT));
    } catch (IllegalArgumentException ignored) {
      return null;
    }
  }

  private static final class CursorState {
    private final List<List<Object>> rows;
    private int offset;

    private CursorState(final List<List<Object>> rows, final int initialOffset) {
      this.rows = rows;
      this.offset = initialOffset;
    }

    private synchronized List<List<Object>> nextBatch(final int fetchSize) {
      if (offset >= rows.size()) {
        return List.of();
      }
      int end = Math.min(offset + fetchSize, rows.size());
      List<List<Object>> slice = rows.subList(offset, end);
      offset = end;
      return slice;
    }

    private synchronized boolean hasMore() {
      return offset < rows.size();
    }
  }

  private static void closeQuietly(final Socket socket) {
    try {
      socket.close();
    } catch (IOException ignored) {
      // best-effort close
    }
  }

  private static String rootMessage(final Throwable throwable) {
    Throwable current = throwable;
    while (current.getCause() != null) {
      current = current.getCause();
    }
    String message = current.getMessage();
    return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
  }

  /** Stops the JDBC socket listener and releases background executors. */
  @Override
  public void destroy() throws Exception {
    running = false;
    ServerSocket socket = serverSocket;
    if (socket != null && !socket.isClosed()) {
      socket.close();
    }
    acceptExecutor.shutdownNow();
    connectionExecutor.shutdownNow();
  }

  private record ConnectionSession(
      FederationJdbcDriverService.DriverSession driverSession,
      String contextId,
      String loginSubject,
      Map<String, CursorState> cursors) {

    private ConnectionSession withContextId(final String resolvedContextId) {
      return resolvedContextId == null || resolvedContextId.isBlank()
          ? this
          : new ConnectionSession(driverSession, resolvedContextId, loginSubject, cursors);
    }
  }

  private record RequestOutcome(ConnectionSession session, SocketResponse response) {}

  private record SocketRequest(
      String action,
      String loginSubject,
      String password,
      String catalogCode,
      String tenantId,
      String contextId,
      String schema,
      String catalogPattern,
      String schemaPattern,
      String tablePattern,
      String columnPattern,
      List<String> types,
      String sql,
      String defaultSchema,
      Boolean unique,
      Boolean approximate,
      List<SocketRequest> batch,
      List<Object> parameters,
      Integer maxRows,
      String oneTimeCode,
      String accessToken,
      String executionId,
      String executionMode,
      String cursorId,
      Integer fetchSize) {
    @Override
    public String toString() {
      return "SocketRequest[REDACTED]";
    }
  }

  private record SocketResponse(
      Boolean success,
      String errorMessage,
      FederationJdbcDriverModels.PingResult pingResult,
      FederationJdbcDriverModels.TabularResult tabularResult,
      FederationQueryModels.SqlQueryResult queryResult,
      FederationQueryModels.SqlUpdateResult updateResult,
      List<SocketResponse> batchResults,
      String errorCode,
      String messageKey,
      String sqlState,
      String cursorId,
      Boolean hasMore) {
    private SocketResponse(
        Boolean success,
        String errorMessage,
        FederationJdbcDriverModels.PingResult pingResult,
        FederationJdbcDriverModels.TabularResult tabularResult,
        FederationQueryModels.SqlQueryResult queryResult,
        FederationQueryModels.SqlUpdateResult updateResult,
        List<SocketResponse> batchResults) {
      this(
          success,
          errorMessage,
          pingResult,
          tabularResult,
          queryResult,
          updateResult,
          batchResults,
          null,
          null,
          null,
          null,
          null);
    }

    private SocketResponse(
        Boolean success,
        String errorMessage,
        FederationJdbcDriverModels.PingResult pingResult,
        FederationJdbcDriverModels.TabularResult tabularResult,
        FederationQueryModels.SqlQueryResult queryResult,
        FederationQueryModels.SqlUpdateResult updateResult,
        List<SocketResponse> batchResults,
        String errorCode,
        String messageKey,
        String sqlState) {
      this(
          success,
          errorMessage,
          pingResult,
          tabularResult,
          queryResult,
          updateResult,
          batchResults,
          errorCode,
          messageKey,
          sqlState,
          null,
          null);
    }

    private static SocketResponse error(Exception failure) {
      if (failure instanceof FederationSqlWriteException write) {
        return new SocketResponse(
            false,
            write.getMessage(),
            null,
            null,
            null,
            null,
            null,
            write.errorCode().name(),
            write.messageKey(),
            switch (write.errorCode()) {
              case SQL_WRITE_PROTECTED -> "42501";
              case SQL_WRITE_OWNERSHIP_UNAVAILABLE -> "55000";
              default -> "42000";
            });
      }
      if (failure instanceof SqlDiagnosticCarrier carrier) {
        SqlDiagnostic diag = carrier.diagnostic();
        return new SocketResponse(
            false,
            diag.detail() != null ? diag.detail() : failure.getMessage(),
            null,
            null,
            null,
            null,
            null,
            diag.errorCode(),
            diag.messageKey(),
            diag.sqlState() != null ? diag.sqlState() : "HY000");
      }
      if (failure
          instanceof
          org.simplepoint.plugin.rbac.core.api.authentication.CredentialAuthenticationException
                  credential) {
        return new SocketResponse(
            false,
            credential.getMessage(),
            null,
            null,
            null,
            null,
            null,
            credential.remoteErrorCode(),
            credential.messageKey(),
            credential.code()
                    == org.simplepoint.plugin.rbac.core.api.authentication
                        .CredentialAuthenticationException.Code.UNAVAILABLE
                ? "08004"
                : "28000");
      }
      return error(rootMessage(failure));
    }

    private static SocketResponse error(final String errorMessage) {
      return new SocketResponse(false, errorMessage, null, null, null, null, null);
    }

    private static SocketResponse cursorPage(
        final FederationQueryModels.SqlQueryResult page,
        final String cursorId,
        final boolean hasMore) {
      return new SocketResponse(
          true, null, null, null, page, null, null, null, null, null, cursorId, hasMore);
    }

    private static SocketResponse ok() {
      return new SocketResponse(true, null, null, null, null, null, null);
    }

    private static SocketResponse ping(final FederationJdbcDriverModels.PingResult pingResult) {
      return new SocketResponse(true, null, pingResult, null, null, null, null);
    }

    private static SocketResponse tabular(
        final FederationJdbcDriverModels.TabularResult tabularResult) {
      return new SocketResponse(true, null, null, tabularResult, null, null, null);
    }

    private static SocketResponse query(final FederationQueryModels.SqlQueryResult queryResult) {
      return new SocketResponse(true, null, null, null, queryResult, null, null);
    }

    private static SocketResponse update(final FederationQueryModels.SqlUpdateResult updateResult) {
      return new SocketResponse(true, null, null, null, null, updateResult, null);
    }

    private static SocketResponse batch(final List<SocketResponse> batchResults) {
      return new SocketResponse(true, null, null, null, null, null, batchResults);
    }
  }
}
