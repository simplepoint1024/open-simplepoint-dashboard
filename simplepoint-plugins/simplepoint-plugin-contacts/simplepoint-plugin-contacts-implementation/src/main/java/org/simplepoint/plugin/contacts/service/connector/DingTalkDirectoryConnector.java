package org.simplepoint.plugin.contacts.service.connector;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectionTestResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorRuntimeConfig;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorType;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryDepartmentRecord;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryFetchResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryUserRecord;
import org.simplepoint.plugin.contacts.api.ExternalDirectoryConnector;
import org.simplepoint.plugin.contacts.service.DirectoryEndpointSafetyValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * DingTalk (钉钉) OpenAPI directory connector fetching departments and users via {@code /gettoken},
 * {@code /topapi/v2/department/listsub}, and {@code /topapi/v2/user/list}.
 */
@Component
public class DingTalkDirectoryConnector implements ExternalDirectoryConnector {

  public static final String DEFAULT_BASE_URL = "https://oapi.dingtalk.com";
  private static final int MAX_DEPARTMENTS = 500;
  private static final int MAX_USER_PAGES_PER_DEPT = 50;
  private static final int PAGE_SIZE = 100;

  private final DirectoryEndpointSafetyValidator endpointValidator;
  private final DirectoryHttpConnectorSupport httpSupport;

  /** Creates the DingTalk connector backed by the platform SSRF endpoint validator. */
  @Autowired
  public DingTalkDirectoryConnector(final DirectoryEndpointSafetyValidator endpointValidator) {
    this(endpointValidator, new DirectoryHttpConnectorSupport());
  }

  DingTalkDirectoryConnector(
      final DirectoryEndpointSafetyValidator endpointValidator,
      final DirectoryHttpConnectorSupport httpSupport) {
    this.endpointValidator = endpointValidator;
    this.httpSupport = httpSupport;
  }

  @Override
  public DirectoryConnectorType type() {
    return DirectoryConnectorType.DINGTALK;
  }

  @Override
  public String defaultEndpointUrl() {
    return DEFAULT_BASE_URL;
  }

  @Override
  public DirectoryConnectionTestResult testConnection(final DirectoryConnectorRuntimeConfig config) {
    long started = System.nanoTime();
    try {
      String baseUrl = resolveBaseUrl(config);
      String token = fetchAccessToken(baseUrl, config);
      List<DirectoryDepartmentRecord> departments = fetchDepartments(baseUrl, token, true);
      List<DirectoryUserRecord> users =
          fetchUsers(baseUrl, token, departments, config.fieldMapping(), true);
      long latencyMs = Math.max(1L, (System.nanoTime() - started) / 1_000_000L);
      return new DirectoryConnectionTestResult(
          config.connectorId(),
          type(),
          true,
          latencyMs,
          departments.size(),
          users.size(),
          "钉钉通讯录连接测试成功",
          Instant.now());
    } catch (ContactsException ex) {
      long latencyMs = Math.max(1L, (System.nanoTime() - started) / 1_000_000L);
      return new DirectoryConnectionTestResult(
          config.connectorId(), type(), false, latencyMs, 0, 0, ex.getMessage(), Instant.now());
    }
  }

  @Override
  public DirectoryFetchResult fetchDirectory(final DirectoryConnectorRuntimeConfig config) {
    String baseUrl = resolveBaseUrl(config);
    String token = fetchAccessToken(baseUrl, config);
    List<DirectoryDepartmentRecord> departments = fetchDepartments(baseUrl, token, false);
    List<DirectoryUserRecord> users =
        fetchUsers(baseUrl, token, departments, config.fieldMapping(), false);
    return new DirectoryFetchResult(departments, users);
  }

  private String resolveBaseUrl(final DirectoryConnectorRuntimeConfig config) {
    String raw =
        config.endpointUrl() == null || config.endpointUrl().isBlank()
            ? DEFAULT_BASE_URL
            : config.endpointUrl().trim();
    return endpointValidator.validateHttpEndpoint(raw).toString();
  }

  private String fetchAccessToken(
      final String baseUrl, final DirectoryConnectorRuntimeConfig config) {
    String appKey = requireCredential(config.appKeyOrBindDn(), "钉钉 AppKey 不能为空");
    String appSecret = requireCredential(config.secret(), "钉钉 AppSecret 不能为空");
    String url =
        baseUrl
            + "/gettoken?appkey="
            + DirectoryHttpConnectorSupport.encodeQuery(appKey)
            + "&appsecret="
            + DirectoryHttpConnectorSupport.encodeQuery(appSecret);
    JsonNode json = httpSupport.getJson(url, Map.of());
    ensureZeroErrcode(json, "获取钉钉 access_token 失败");
    String token = DirectoryHttpConnectorSupport.textOrNull(json.get("access_token"));
    if (token == null) {
      throw DirectoryHttpConnectorSupport.remoteError("钉钉未返回有效 access_token");
    }
    return token;
  }

  private List<DirectoryDepartmentRecord> fetchDepartments(
      final String baseUrl, final String token, final boolean sampleOnly) {
    List<DirectoryDepartmentRecord> collected = new ArrayList<>();
    Set<Long> visited = new LinkedHashSet<>();
    Deque<Long> queue = new ArrayDeque<>();
    queue.add(1L);
    visited.add(1L);

    String url =
        baseUrl
            + "/topapi/v2/department/listsub?access_token="
            + DirectoryHttpConnectorSupport.encodeQuery(token);
    while (!queue.isEmpty() && collected.size() < MAX_DEPARTMENTS) {
      long parentId = queue.poll();
      JsonNode json = httpSupport.postJson(url, Map.of(), Map.of("dept_id", parentId));
      ensureZeroErrcode(json, "查询钉钉子部门失败");
      JsonNode result = json.path("result");
      if (result.isArray()) {
        for (JsonNode item : result) {
          if (collected.size() >= MAX_DEPARTMENTS) {
            break;
          }
          long deptId = item.path("dept_id").asLong(-1L);
          String name = DirectoryHttpConnectorSupport.textOrNull(item.get("name"));
          if (deptId <= 0 || name == null) {
            continue;
          }
          long itemParent = item.path("parent_id").asLong(parentId);
          collected.add(
              new DirectoryDepartmentRecord(
                  String.valueOf(deptId),
                  name,
                  itemParent <= 1L ? null : String.valueOf(itemParent),
                  null));
          if (!sampleOnly && visited.add(deptId)) {
            queue.add(deptId);
          }
        }
      }
      if (sampleOnly) {
        break;
      }
    }
    return collected;
  }

  private List<DirectoryUserRecord> fetchUsers(
      final String baseUrl,
      final String token,
      final List<DirectoryDepartmentRecord> departments,
      final Map<String, String> fieldMapping,
      final boolean sampleOnly) {
    Map<String, String> deptNameById = new LinkedHashMap<>();
    List<Long> deptIds = new ArrayList<>();
    deptIds.add(1L);
    for (DirectoryDepartmentRecord dept : departments) {
      deptNameById.put(dept.externalId(), dept.name());
      try {
        long parsed = Long.parseLong(dept.externalId());
        if (parsed != 1L) {
          deptIds.add(parsed);
        }
      } catch (NumberFormatException ignored) {
        // Skip non-numeric external IDs.
      }
    }
    if (sampleOnly && deptIds.size() > 2) {
      deptIds = deptIds.subList(0, 2);
    }

    String url =
        baseUrl
            + "/topapi/v2/user/list?access_token="
            + DirectoryHttpConnectorSupport.encodeQuery(token);
    Map<String, DirectoryUserRecord> usersById = new LinkedHashMap<>();
    for (long deptId : deptIds) {
      long cursor = 0L;
      for (int page = 0; page < MAX_USER_PAGES_PER_DEPT; page++) {
        Map<String, Object> body = Map.of("dept_id", deptId, "cursor", cursor, "size", PAGE_SIZE);
        JsonNode json = httpSupport.postJson(url, Map.of(), body);
        ensureZeroErrcode(json, "查询钉钉部门成员失败");
        JsonNode result = json.path("result");
        JsonNode list = result.path("list");
        if (list.isArray()) {
          for (JsonNode item : list) {
            String userId = DirectoryHttpConnectorSupport.textOrNull(item.get("userid"));
            String name =
                DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "name", "name");
            if (userId == null || name == null) {
              continue;
            }
            String deptKey = String.valueOf(deptId);
            String deptName = deptNameById.getOrDefault(deptKey, null);
            String jobTitle =
                DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "jobTitle", "title");
            String phone =
                DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "phone", "mobile");
            String email =
                DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "email", "email");
            String employeeNo =
                DirectoryHttpConnectorSupport.mappedField(
                    item, fieldMapping, "employeeNo", "job_number");
            boolean active = item.path("active").asBoolean(true);
            usersById.put(
                userId,
                new DirectoryUserRecord(
                    userId, name, deptKey, deptName, jobTitle, phone, email, employeeNo, active));
          }
        }
        boolean hasMore = result.path("has_more").asBoolean(false);
        if (!hasMore || sampleOnly) {
          break;
        }
        cursor = result.path("next_cursor").asLong(-1L);
        if (cursor < 0) {
          break;
        }
      }
    }
    return List.copyOf(usersById.values());
  }

  private static void ensureZeroErrcode(final JsonNode json, final String contextMessage) {
    int errcode = json.path("errcode").asInt(0);
    if (errcode != 0) {
      throw DirectoryHttpConnectorSupport.remoteError(
          contextMessage + " (errcode=" + errcode + ")");
    }
  }

  private static String requireCredential(final String value, final String message) {
    if (value == null || value.isBlank()) {
      throw new ContactsException(
          400, "CONTACTS_CONNECTOR_CONFIG_INVALID", "contacts.error.connectorConfigInvalid", message);
    }
    return value.trim();
  }
}
