package org.simplepoint.plugin.contacts.service.connector;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * Feishu (飞书) OpenAPI directory connector fetching departments and users via
 * {@code /open-apis/auth/v3/tenant_access_token/internal}, {@code /open-apis/contact/v3/departments},
 * and {@code /open-apis/contact/v3/users}.
 */
@Component
public class FeishuDirectoryConnector implements ExternalDirectoryConnector {

  public static final String DEFAULT_BASE_URL = "https://open.feishu.cn";
  private static final int MAX_PAGES = 50;
  private static final int MAX_DEPARTMENTS = 500;

  private final DirectoryEndpointSafetyValidator endpointValidator;
  private final DirectoryHttpConnectorSupport httpSupport;

  /** Creates the Feishu connector backed by the platform SSRF endpoint validator. */
  @Autowired
  public FeishuDirectoryConnector(final DirectoryEndpointSafetyValidator endpointValidator) {
    this(endpointValidator, new DirectoryHttpConnectorSupport());
  }

  FeishuDirectoryConnector(
      final DirectoryEndpointSafetyValidator endpointValidator,
      final DirectoryHttpConnectorSupport httpSupport) {
    this.endpointValidator = endpointValidator;
    this.httpSupport = httpSupport;
  }

  @Override
  public DirectoryConnectorType type() {
    return DirectoryConnectorType.FEISHU;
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
      String token = fetchTenantAccessToken(baseUrl, config);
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
          "飞书通讯录连接测试成功",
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
    String token = fetchTenantAccessToken(baseUrl, config);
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

  private String fetchTenantAccessToken(
      final String baseUrl, final DirectoryConnectorRuntimeConfig config) {
    String appId = requireCredential(config.appKeyOrBindDn(), "飞书 App ID 不能为空");
    String appSecret = requireCredential(config.secret(), "飞书 App Secret 不能为空");
    JsonNode json =
        httpSupport.postJson(
            baseUrl + "/open-apis/auth/v3/tenant_access_token/internal",
            Map.of(),
            Map.of("app_id", appId, "app_secret", appSecret));
    ensureZeroCode(json, "获取飞书 tenant_access_token 失败");
    String token = DirectoryHttpConnectorSupport.textOrNull(json.get("tenant_access_token"));
    if (token == null) {
      throw DirectoryHttpConnectorSupport.remoteError("飞书未返回有效 tenant_access_token");
    }
    return token;
  }

  private List<DirectoryDepartmentRecord> fetchDepartments(
      final String baseUrl, final String token, final boolean sampleOnly) {
    final Map<String, String> headers = Map.of("Authorization", "Bearer " + token);
    List<DirectoryDepartmentRecord> departments = new ArrayList<>();
    String pageToken = null;
    for (int page = 0; page < MAX_PAGES && departments.size() < MAX_DEPARTMENTS; page++) {
      StringBuilder url =
          new StringBuilder(baseUrl)
              .append("/open-apis/contact/v3/departments?parent_department_id=0&fetch_child=true&page_size=50");
      if (pageToken != null) {
        url.append("&page_token=").append(DirectoryHttpConnectorSupport.encodeQuery(pageToken));
      }
      JsonNode json = httpSupport.getJson(url.toString(), headers);
      ensureZeroCode(json, "查询飞书部门列表失败");
      JsonNode data = json.path("data");
      JsonNode items = data.path("items");
      if (items.isArray()) {
        for (JsonNode item : items) {
          if (departments.size() >= MAX_DEPARTMENTS) {
            break;
          }
          String id =
              firstNonNull(
                  DirectoryHttpConnectorSupport.textOrNull(item.get("open_department_id")),
                  DirectoryHttpConnectorSupport.textOrNull(item.get("department_id")));
          String name = DirectoryHttpConnectorSupport.textOrNull(item.get("name"));
          if (id == null || name == null) {
            continue;
          }
          String parentId =
              DirectoryHttpConnectorSupport.textOrNull(item.get("parent_department_id"));
          Integer order = parseOrder(item.get("order"));
          departments.add(
              new DirectoryDepartmentRecord(
                  id, name, "0".equals(parentId) ? null : parentId, order));
        }
      }
      if (sampleOnly || !data.path("has_more").asBoolean(false)) {
        break;
      }
      pageToken = DirectoryHttpConnectorSupport.textOrNull(data.get("page_token"));
      if (pageToken == null) {
        break;
      }
    }
    return departments;
  }

  private List<DirectoryUserRecord> fetchUsers(
      final String baseUrl,
      final String token,
      final List<DirectoryDepartmentRecord> departments,
      final Map<String, String> fieldMapping,
      final boolean sampleOnly) {
    final Map<String, String> headers = Map.of("Authorization", "Bearer " + token);
    Map<String, String> deptNameById = new LinkedHashMap<>();
    List<String> deptIds = new ArrayList<>();
    deptIds.add("0");
    for (DirectoryDepartmentRecord dept : departments) {
      deptNameById.put(dept.externalId(), dept.name());
      if (!"0".equals(dept.externalId())) {
        deptIds.add(dept.externalId());
      }
    }
    if (sampleOnly && deptIds.size() > 2) {
      deptIds = deptIds.subList(0, 2);
    }

    Map<String, DirectoryUserRecord> usersById = new LinkedHashMap<>();
    for (String deptId : deptIds) {
      String pageToken = null;
      for (int page = 0; page < MAX_PAGES; page++) {
        StringBuilder url =
            new StringBuilder(baseUrl)
                .append("/open-apis/contact/v3/users?department_id=")
                .append(DirectoryHttpConnectorSupport.encodeQuery(deptId))
                .append("&page_size=50");
        if (pageToken != null) {
          url.append("&page_token=").append(DirectoryHttpConnectorSupport.encodeQuery(pageToken));
        }
        JsonNode json = httpSupport.getJson(url.toString(), headers);
        ensureZeroCode(json, "查询飞书成员列表失败");
        JsonNode data = json.path("data");
        JsonNode items = data.path("items");
        if (items.isArray()) {
          for (JsonNode item : items) {
            String userId =
                firstNonNull(
                    DirectoryHttpConnectorSupport.textOrNull(item.get("open_id")),
                    DirectoryHttpConnectorSupport.textOrNull(item.get("user_id")));
            String name =
                DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "name", "name");
            if (userId == null || name == null) {
              continue;
            }
            String primaryDeptId = deptId;
            JsonNode deptArray = item.path("department_ids");
            if (deptArray.isArray() && !deptArray.isEmpty()) {
              String first = DirectoryHttpConnectorSupport.textOrNull(deptArray.get(0));
              if (first != null) {
                primaryDeptId = first;
              }
            }
            String deptName = deptNameById.getOrDefault(primaryDeptId, null);
            String jobTitle =
                DirectoryHttpConnectorSupport.mappedField(
                    item, fieldMapping, "jobTitle", "job_title");
            String phone =
                DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "phone", "mobile");
            String email =
                DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "email", "email");
            String employeeNo =
                DirectoryHttpConnectorSupport.mappedField(
                    item, fieldMapping, "employeeNo", "employee_no");
            boolean active = !item.path("status").path("is_resigned").asBoolean(false);
            usersById.put(
                userId,
                new DirectoryUserRecord(
                    userId, name, primaryDeptId, deptName, jobTitle, phone, email, employeeNo, active));
          }
        }
        if (sampleOnly || !data.path("has_more").asBoolean(false)) {
          break;
        }
        pageToken = DirectoryHttpConnectorSupport.textOrNull(data.get("page_token"));
        if (pageToken == null) {
          break;
        }
      }
    }
    return List.copyOf(usersById.values());
  }

  private static Integer parseOrder(final JsonNode node) {
    if (node == null || node.isNull() || node.isMissingNode()) {
      return null;
    }
    try {
      return Integer.valueOf(node.asText().trim());
    } catch (NumberFormatException ex) {
      return null;
    }
  }

  private static String firstNonNull(final String primary, final String fallback) {
    return primary != null ? primary : fallback;
  }

  private static void ensureZeroCode(final JsonNode json, final String contextMessage) {
    int code = json.path("code").asInt(0);
    if (code != 0) {
      throw DirectoryHttpConnectorSupport.remoteError(contextMessage + " (code=" + code + ")");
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
