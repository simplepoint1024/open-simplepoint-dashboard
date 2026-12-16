package org.simplepoint.plugin.dna.jdbc.driver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class DnaJdbcDriverStreamingAndTokenTest {

  @Test
  void shouldParseTokenAndAdvancedPropertiesWithoutPassword() throws Exception {
    Properties props = new Properties();
    props.setProperty("token", "sp_dna_supersecret_token");
    props.setProperty("executionMode", "NATIVE");
    props.setProperty("fetchSize", "2");
    props.setProperty("autoReconnect", "true");

    DnaJdbcModels.ConnectionConfig config =
        DnaJdbcUrlParser.parse(
            "jdbc:simplepoint:dna://127.0.0.1:15432?catalogCode=pg_main", props);
    assertThat(config.accessToken()).isEqualTo("sp_dna_supersecret_token");
    assertThat(config.executionMode()).isEqualTo("NATIVE");
    assertThat(config.defaultFetchSize()).isEqualTo(2);
    assertThat(config.autoReconnect()).isTrue();
    assertThat(config.toString()).doesNotContain("sp_dna_supersecret_token");
  }

  @Test
  void parameterMetaDataShouldIgnoreQuotedAndCommentedQuestionMarks() throws Exception {
    DnaJdbcParameterMetaData meta =
        new DnaJdbcParameterMetaData(
            "SELECT '?' /* ? */ FROM t WHERE a = ? AND b = ? -- ?\n AND c = ?");
    assertThat(meta.getParameterCount()).isEqualTo(3);
    assertThat(meta.getParameterMode(1)).isEqualTo(java.sql.ParameterMetaData.parameterModeIn);
  }

  @Test
  void shouldStreamChunkedCursorRowsAndBindJavaTimeParameters() throws Exception {
    ObjectMapper mapper =
        new ObjectMapper()
            .findAndRegisterModules()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    List<String> actions = new CopyOnWriteArrayList<>();
    List<Object> receivedParams = new CopyOnWriteArrayList<>();
    var executor = Executors.newSingleThreadExecutor();

    try (ServerSocket server = new ServerSocket(0)) {
      final Future<?> serverFuture =
          executor.submit(
              () -> {
                try (Socket socket = server.accept();
                    DataInputStream in =
                        new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                    DataOutputStream out =
                        new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()))) {
                  while (true) {
                    int len = in.readInt();
                    DnaJdbcModels.SocketRequest req =
                        mapper.readValue(in.readNBytes(len), DnaJdbcModels.SocketRequest.class);
                    actions.add(req.action());
                    DnaJdbcModels.SocketResponse resp =
                        switch (req.action()) {
                          case "CONNECT" -> {
                            assertThat(req.accessToken()).isEqualTo("sp_dna_token123");
                            yield new DnaJdbcModels.SocketResponse(
                                true,
                                null,
                                new DnaJdbcModels.PingResult(
                                    "pg",
                                    "t1",
                                    "ctx-1",
                                    "u1",
                                    "sp_dna_token...",
                                    "SimplePoint DNA Federation",
                                    "1.0",
                                    "public"),
                                null,
                                null,
                                null,
                                null);
                          }
                          case "QUERY_OPEN" -> {
                            assertThat(req.executionMode()).isEqualTo("NATIVE");
                            assertThat(req.fetchSize()).isEqualTo(2);
                            if (req.parameters() != null) {
                              receivedParams.addAll(req.parameters());
                            }
                            yield new DnaJdbcModels.SocketResponse(
                                true,
                                null,
                                null,
                                null,
                                new DnaJdbcModels.QueryResult(
                                    List.of(
                                        new DnaJdbcModels.ColumnDef(
                                            "id", "INTEGER", java.sql.Types.INTEGER)),
                                    List.of(List.of(1), List.of(2)),
                                    false,
                                    2L),
                                null,
                                null,
                                null,
                                null,
                                null,
                                "cur-1",
                                true);
                          }
                          case "QUERY_FETCH" ->
                              new DnaJdbcModels.SocketResponse(
                                  true,
                                  null,
                                  null,
                                  null,
                                  new DnaJdbcModels.QueryResult(
                                      List.of(), List.of(List.of(3)), false, 1L),
                                  null,
                                  null,
                                  null,
                                  null,
                                  null,
                                  null,
                                  false);
                          case "PING", "CLOSE", "QUERY_CLOSE" ->
                              new DnaJdbcModels.SocketResponse(
                                  true, null, null, null, null, null, null);
                          default -> throw new IllegalStateException("Unexpected: " + req.action());
                        };
                    byte[] bytes = mapper.writeValueAsBytes(resp);
                    out.writeInt(bytes.length);
                    out.write(bytes);
                    out.flush();
                    if ("CLOSE".equals(req.action())) {
                      return null;
                    }
                  }
                }
              });

      Properties props = new Properties();
      props.setProperty("token", "sp_dna_token123");
      props.setProperty("executionMode", "NATIVE");
      props.setProperty("fetchSize", "2");

      try (Connection conn =
          new DnaJdbcDriver()
              .connect("jdbc:simplepoint:dna://127.0.0.1:" + server.getLocalPort(), props)) {
        assertThat(conn.isValid(2)).isTrue();
        try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM events WHERE day = ?")) {
          assertThat(ps.getParameterMetaData().getParameterCount()).isEqualTo(1);
          ps.setObject(1, LocalDate.of(2026, 12, 15));
          List<Integer> ids = new ArrayList<>();
          try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
              ids.add(rs.getInt(1));
            }
          }
          assertThat(ids).containsExactly(1, 2, 3);
        }
        try (Statement st = conn.createStatement()) {
          st.addBatch("DELETE FROM events");
          assertThatThrownBy(st::executeBatch)
              .isInstanceOf(SQLFeatureNotSupportedException.class)
              .hasMessageContaining("Runtime Record API");
        }
      }

      serverFuture.get();
      assertThat(actions).containsExactly("CONNECT", "PING", "QUERY_OPEN", "QUERY_FETCH", "CLOSE");
      assertThat(receivedParams).containsExactly("2026-12-15");
    } finally {
      executor.shutdownNow();
    }
  }
}
