package org.simplepoint.plugin.contacts.service.connector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Hashtable;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.naming.Context;
import javax.naming.NamingEnumeration;
import javax.naming.directory.BasicAttributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.SearchControls;
import javax.naming.directory.SearchResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectionTestResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorRuntimeConfig;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorType;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryFetchResult;
import org.simplepoint.plugin.contacts.service.DirectoryEndpointSafetyValidator;

/** Integration and unit tests for WeCom, DingTalk, Feishu, and LDAP/AD directory connectors. */
class ExternalDirectoryConnectorsTest {

  private HttpServer server;

  @AfterEach
  void tearDown() {
    if (server != null) {
      server.stop(0);
      server = null;
    }
  }

  @Test
  void weComConnectorAuthenticatesAndFetchesDepartmentsAndUsers() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/cgi-bin/gettoken",
        ex -> {
          String query = ex.getRequestURI().getRawQuery();
          if (query != null && query.contains("corpid=ww-corp-1") && query.contains("corpsecret=wecom-secret")) {
            writeJson(ex, 200, "{\"errcode\":0,\"errmsg\":\"ok\",\"access_token\":\"wc-tok-1\"}");
          } else {
            writeJson(ex, 200, "{\"errcode\":40013,\"errmsg\":\"invalid corpid\"}");
          }
        });
    server.createContext(
        "/cgi-bin/department/list",
        ex ->
            writeJson(
                ex,
                200,
                """
                {
                  "errcode": 0,
                  "department": [
                    {"id": 1, "name": "总部", "parentid": 0, "order": 1},
                    {"id": 10, "name": "研发中心", "parentid": 1, "order": 2}
                  ]
                }
                """));
    server.createContext(
        "/cgi-bin/user/list",
        ex ->
            writeJson(
                ex,
                200,
                """
                {
                  "errcode": 0,
                  "userlist": [
                    {
                      "userid": "zhangsan",
                      "name": "张三",
                      "department": [10],
                      "position": "后端架构师",
                      "mobile": "13800001111",
                      "email": "zhangsan@acme.cn",
                      "status": 1
                    }
                  ]
                }
                """));
    server.start();

    String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    WeComDirectoryConnector connector =
        new WeComDirectoryConnector(new DirectoryEndpointSafetyValidator(Set.of("127.0.0.1")));
    DirectoryConnectorRuntimeConfig config =
        new DirectoryConnectorRuntimeConfig(
            "conn-wc",
            "t-1",
            "wecom-main",
            "企业微信",
            DirectoryConnectorType.WECOM,
            baseUrl,
            "ww-corp-1",
            null,
            "wecom-secret",
            null,
            null,
            null,
            Map.of());

    DirectoryConnectionTestResult probe = connector.testConnection(config);
    assertTrue(probe.reachable());
    assertEquals(2, probe.departmentsSampled());
    assertEquals(1, probe.usersSampled());

    DirectoryFetchResult result = connector.fetchDirectory(config);
    assertEquals(2, result.departments().size());
    assertEquals(1, result.users().size());
    assertEquals("张三", result.users().getFirst().name());
    assertEquals("研发中心", result.users().getFirst().departmentName());
    assertEquals("后端架构师", result.users().getFirst().jobTitle());
    assertEquals("13800001111", result.users().getFirst().phone());

    DirectoryConnectorRuntimeConfig badCreds =
        new DirectoryConnectorRuntimeConfig(
            "conn-wc",
            "t-1",
            "wecom-main",
            "企业微信",
            DirectoryConnectorType.WECOM,
            baseUrl,
            "wrong",
            null,
            "bad",
            null,
            null,
            null,
            Map.of());
    assertFalse(connector.testConnection(badCreds).reachable());
  }

  @Test
  void dingTalkConnectorTraversesSubDepartmentsAndPaginatesUsers() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/gettoken",
        ex -> writeJson(ex, 200, "{\"errcode\":0,\"access_token\":\"dt-tok-1\"}"));
    server.createContext(
        "/topapi/v2/department/listsub",
        ex -> {
          String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          if (body.contains("\"dept_id\":1")) {
            writeJson(
                ex,
                200,
                "{\"errcode\":0,\"result\":[{\"dept_id\":20,\"name\":\"产品部\",\"parent_id\":1}]}");
          } else {
            writeJson(ex, 200, "{\"errcode\":0,\"result\":[]}");
          }
        });
    server.createContext(
        "/topapi/v2/user/list",
        ex -> {
          String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          if (body.contains("\"dept_id\":20") && body.contains("\"cursor\":0")) {
            writeJson(
                ex,
                200,
                """
                {
                  "errcode": 0,
                  "result": {
                    "has_more": true,
                    "next_cursor": 1,
                    "list": [
                      {
                        "userid": "dt-u1",
                        "name": "李四",
                        "title": "产品经理",
                        "mobile": "13900002222",
                        "email": "lisi@acme.cn",
                        "job_number": "D001",
                        "active": true
                      }
                    ]
                  }
                }
                """);
          } else if (body.contains("\"dept_id\":20") && body.contains("\"cursor\":1")) {
            writeJson(
                ex,
                200,
                """
                {
                  "errcode": 0,
                  "result": {
                    "has_more": false,
                    "list": [
                      {
                        "userid": "dt-u2",
                        "name": "王五",
                        "title": "设计师",
                        "mobile": "13900003333",
                        "email": "wangwu@acme.cn",
                        "job_number": "D002",
                        "active": true
                      }
                    ]
                  }
                }
                """);
          } else {
            writeJson(ex, 200, "{\"errcode\":0,\"result\":{\"has_more\":false,\"list\":[]}}");
          }
        });
    server.start();

    String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    DingTalkDirectoryConnector connector =
        new DingTalkDirectoryConnector(new DirectoryEndpointSafetyValidator(Set.of("127.0.0.1")));
    DirectoryConnectorRuntimeConfig config =
        new DirectoryConnectorRuntimeConfig(
            "conn-dt",
            "t-1",
            "dingtalk-main",
            "钉钉",
            DirectoryConnectorType.DINGTALK,
            baseUrl,
            null,
            "ding-app-key",
            "ding-app-secret",
            null,
            null,
            null,
            Map.of());

    assertTrue(connector.testConnection(config).reachable());
    DirectoryFetchResult result = connector.fetchDirectory(config);
    assertEquals(1, result.departments().size());
    assertEquals("产品部", result.departments().getFirst().name());
    assertEquals(2, result.users().size());
    assertEquals("D001", result.users().get(0).employeeNo());
    assertEquals("王五", result.users().get(1).name());
  }

  @Test
  void feishuConnectorAuthenticatesWithBearerTokenAndPaginatesDepartmentsAndUsers()
      throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/open-apis/auth/v3/tenant_access_token/internal",
        ex -> writeJson(ex, 200, "{\"code\":0,\"tenant_access_token\":\"fs-tok-1\"}"));
    server.createContext(
        "/open-apis/contact/v3/departments",
        ex -> {
          if (!"Bearer fs-tok-1".equals(ex.getRequestHeaders().getFirst("Authorization"))) {
            writeJson(ex, 401, "{\"code\":99991663,\"msg\":\"invalid token\"}");
            return;
          }
          writeJson(
              ex,
              200,
              """
              {
                "code": 0,
                "data": {
                  "has_more": false,
                  "items": [
                    {"open_department_id": "od-1", "name": "平台工程部", "parent_department_id": "0", "order": "10"}
                  ]
                }
              }
              """);
        });
    server.createContext(
        "/open-apis/contact/v3/users",
        ex -> {
          String query = ex.getRequestURI().getRawQuery();
          if (query != null && query.contains("department_id=od-1")) {
            writeJson(
                ex,
                200,
                """
                {
                  "code": 0,
                  "data": {
                    "has_more": false,
                    "items": [
                      {
                        "open_id": "ou-100",
                        "name": "赵六",
                        "department_ids": ["od-1"],
                        "job_title": "SRE 负责人",
                        "mobile": "+8613700004444",
                        "email": "zhaoliu@acme.cn",
                        "employee_no": "F100",
                        "status": {"is_resigned": false}
                      }
                    ]
                  }
                }
                """);
          } else {
            writeJson(ex, 200, "{\"code\":0,\"data\":{\"has_more\":false,\"items\":[]}}");
          }
        });
    server.start();

    String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    FeishuDirectoryConnector connector =
        new FeishuDirectoryConnector(new DirectoryEndpointSafetyValidator(Set.of("127.0.0.1")));
    DirectoryConnectorRuntimeConfig config =
        new DirectoryConnectorRuntimeConfig(
            "conn-fs",
            "t-1",
            "feishu-main",
            "飞书",
            DirectoryConnectorType.FEISHU,
            baseUrl,
            null,
            "cli_app_id",
            "cli_app_secret",
            null,
            null,
            null,
            Map.of());

    assertTrue(connector.testConnection(config).reachable());
    DirectoryFetchResult result = connector.fetchDirectory(config);
    assertEquals(1, result.departments().size());
    assertEquals("平台工程部", result.departments().getFirst().name());
    assertEquals(1, result.users().size());
    assertEquals("赵六", result.users().getFirst().name());
    assertEquals("F100", result.users().getFirst().employeeNo());
    assertTrue(result.users().getFirst().active());
  }

  @Test
  @SuppressWarnings("unchecked")
  void ldapConnectorValidatesUrlsFiltersEscapingAndMapsJndiEntries() throws Exception {
    // Filter escaping per RFC 4515
    assertEquals(
        "alice\\2a\\28admin\\29\\5c\\00",
        LdapDirectoryConnector.escapeFilterValue("alice*(admin)\\\0"));

    // Invalid LDAP URLs / DNs / filters rejected before opening any socket
    DirectoryEndpointSafetyValidator validator = new DirectoryEndpointSafetyValidator(Set.of());
    assertThrows(
        ContactsException.class, () -> validator.validateLdapEndpoint("http://ldap.acme.internal:389"));
    assertThrows(
        ContactsException.class,
        () -> validator.validateLdapEndpoint("ldaps://admin:pass@ldap.acme.com:636"));
    assertThrows(
        ContactsException.class, () -> validator.validateLdapEndpoint("ldap://169.254.169.254:389"));
    assertThrows(
        ContactsException.class,
        () -> DirectoryEndpointSafetyValidator.validateLdapDn("invalid-dn-no-equals", "Base DN"));
    assertThrows(
        ContactsException.class,
        () -> DirectoryEndpointSafetyValidator.validateLdapDn("dc=acme\r\ndc=com", "Base DN"));
    assertThrows(
        ContactsException.class,
        () -> DirectoryEndpointSafetyValidator.validateLdapFilter("(uid=alice)(extra=1)", "(objectClass=*)"));
    assertThrows(
        ContactsException.class,
        () -> DirectoryEndpointSafetyValidator.validateLdapFilter("((objectClass=person)", "(objectClass=*)"));

    // HTTP SSRF validation blocks metadata, loopback, RFC1918, non-HTTPS
    assertThrows(
        ContactsException.class,
        () -> validator.validateHttpEndpoint("http://qyapi.weixin.qq.com"));
    assertThrows(
        ContactsException.class,
        () -> validator.validateHttpEndpoint("https://169.254.169.254/latest/meta-data"));
    assertThrows(
        ContactsException.class,
        () -> validator.validateHttpEndpoint("https://127.0.0.1/cgi-bin/gettoken"));
    assertThrows(
        ContactsException.class,
        () -> validator.validateHttpEndpoint("https://10.0.0.5/cgi-bin/gettoken"));
    assertThrows(
        ContactsException.class,
        () -> validator.validateHttpEndpoint("https://192.168.1.10/cgi-bin/gettoken"));
    assertThrows(
        ContactsException.class,
        () -> validator.validateHttpEndpoint("https://user:secret@qyapi.weixin.qq.com"));
    assertNotNull(validator.validateHttpEndpoint("https://qyapi.weixin.qq.com/"));

    // Mock JNDI DirContext verifies environment timeouts, search filters, attribute mapping & closing
    final DirContext mockCtx = mock(DirContext.class);
    final NamingEnumeration<SearchResult> deptEnum = mock(NamingEnumeration.class);
    final NamingEnumeration<SearchResult> userEnum = mock(NamingEnumeration.class);

    BasicAttributes deptAttrs = new BasicAttributes(true);
    deptAttrs.put("ou", "Engineering");
    deptAttrs.put("entryUUID", "dept-eng-1");
    SearchResult deptEntry = new SearchResult("ou=Engineering", null, deptAttrs);
    deptEntry.setNameInNamespace("ou=Engineering,dc=acme,dc=com");

    BasicAttributes userAttrs = new BasicAttributes(true);
    userAttrs.put("uid", "jdoe");
    userAttrs.put("displayName", "Jane Doe");
    userAttrs.put("ou", "Engineering");
    userAttrs.put("title", "Principal Engineer");
    userAttrs.put("mobile", "+14155550100");
    userAttrs.put("mail", "jane@acme.com");
    userAttrs.put("employeeNumber", "AD-99");
    SearchResult userEntry = new SearchResult("uid=jdoe,ou=Engineering", null, userAttrs);
    userEntry.setNameInNamespace("uid=jdoe,ou=Engineering,dc=acme,dc=com");

    when(deptEnum.hasMore()).thenReturn(true, false);
    when(deptEnum.next()).thenReturn(deptEntry);
    when(userEnum.hasMore()).thenReturn(true, false);
    when(userEnum.next()).thenReturn(userEntry);

    when(mockCtx.search(
            eq("dc=acme,dc=com"),
            eq(LdapDirectoryConnector.DEFAULT_DEPT_FILTER),
            any(SearchControls.class)))
        .thenReturn(deptEnum);
    when(mockCtx.search(
            eq("dc=acme,dc=com"),
            eq(LdapDirectoryConnector.DEFAULT_USER_FILTER),
            any(SearchControls.class)))
        .thenReturn(userEnum);

    AtomicReference<Hashtable<String, String>> capturedEnv = new AtomicReference<>();
    LdapDirectoryConnector ldapConnector =
        new LdapDirectoryConnector(
            new DirectoryEndpointSafetyValidator(Set.of("ldap.acme.internal")),
            env -> {
              capturedEnv.set(env);
              return mockCtx;
            });

    DirectoryConnectorRuntimeConfig config =
        new DirectoryConnectorRuntimeConfig(
            "conn-ldap",
            "t-1",
            "corp-ad",
            "Corp AD",
            DirectoryConnectorType.LDAP,
            "ldaps://ldap.acme.internal:636",
            null,
            "cn=readonly,dc=acme,dc=com",
            "bind-secret-123",
            "dc=acme,dc=com",
            null,
            null,
            Map.of());

    final DirectoryFetchResult fetched = ldapConnector.fetchDirectory(config);
    assertEquals("com.sun.jndi.ldap.LdapCtxFactory", capturedEnv.get().get(Context.INITIAL_CONTEXT_FACTORY));
    assertEquals("5000", capturedEnv.get().get("com.sun.jndi.ldap.connect.timeout"));
    assertEquals("10000", capturedEnv.get().get("com.sun.jndi.ldap.read.timeout"));
    assertEquals("ignore", capturedEnv.get().get(Context.REFERRAL));
    assertEquals("simple", capturedEnv.get().get(Context.SECURITY_AUTHENTICATION));

    assertEquals(1, fetched.departments().size());
    assertEquals("Engineering", fetched.departments().getFirst().name());
    assertEquals(1, fetched.users().size());
    assertEquals("Jane Doe", fetched.users().getFirst().name());
    assertEquals("jane@acme.com", fetched.users().getFirst().email());
    assertEquals("AD-99", fetched.users().getFirst().employeeNo());

    verify(deptEnum).close();
    verify(userEnum).close();
    verify(mockCtx).close();
  }

  private static void writeJson(
      final HttpExchange exchange, final int status, final String json) throws IOException {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
    exchange.sendResponseHeaders(status, bytes.length);
    try (var out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }
}
