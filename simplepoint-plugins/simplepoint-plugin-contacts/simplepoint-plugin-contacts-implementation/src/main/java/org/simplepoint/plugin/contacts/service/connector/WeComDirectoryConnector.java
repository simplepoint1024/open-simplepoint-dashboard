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
 * WeCom (企业微信) OpenAPI directory connector fetching departments and users via
 * {@code /cgi-bin/gettoken}, {@code /cgi-bin/department/list}, and {@code /cgi-bin/user/list}.
 */
@Component
public class WeComDirectoryConnector implements ExternalDirectoryConnector {

  public static final String DEFAULT_BASE_URL = "https://qyapi.weixin.qq.com";
  private static final int MAX_DEPARTMENTS = 500;

  private final DirectoryEndpointSafetyValidator endpointValidator;
  private final DirectoryHttpConnectorSupport httpSupport;

  /** Creates the WeCom connector backed by the platform SSRF endpoint validator. */
  @Autowired
  public WeComDirectoryConnector(final DirectoryEndpointSafetyValidator endpointValidator) {
    this(endpointValidator, new DirectoryHttpConnectorSupport());
  }

  WeComDirectoryConnector(
      final DirectoryEndpointSafetyValidator endpointValidator,
      final DirectoryHttpConnectorSupport httpSupport) {
    this.endpointValidator = endpointValidator;
    this.httpSupport = httpSupport;
  }

  @Override
  public DirectoryConnectorType type() {
    return DirectoryConnectorType.WECOM;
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
      List<DirectoryDepartmentRecord> departments = fetchDepartments(baseUrl, token);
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
          "企业微信通讯录连接测试成功",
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
    List<DirectoryDepartmentRecord> departments = fetchDepartments(baseUrl, token);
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
    String corpId = requireCredential(config.corpOrTenantId(), "企业微信 CorpID 不能为空");
    String secret = requireCredential(config.secret(), "企业微信通讯录 Secret 不能为空");
    String url =
        baseUrl
            + "/cgi-bin/gettoken?corpid="
            + DirectoryHttpConnectorSupport.encodeQuery(corpId)
            + "&corpsecret="
            + DirectoryHttpConnectorSupport.encodeQuery(secret);
    JsonNode json = httpSupport.getJson(url, Map.of());
    ensureZeroErrcode(json, "获取企业微信 access_token 失败");
    String token = DirectoryHttpConnectorSupport.textOrNull(json.get("access_token"));
    if (token == null) {
      throw DirectoryHttpConnectorSupport.remoteError("企业微信未返回有效 access_token");
    }
    return token;
  }

  private List<DirectoryDepartmentRecord> fetchDepartments(
      final String baseUrl, final String token) {
    String url =
        baseUrl
            + "/cgi-bin/department/list?access_token="
            + DirectoryHttpConnectorSupport.encodeQuery(token);
    JsonNode json = httpSupport.getJson(url, Map.of());
    ensureZeroErrcode(json, "查询企业微信部门列表失败");
    List<DirectoryDepartmentRecord> departments = new ArrayList<>();
    JsonNode array = json.path("department");
    if (array.isArray()) {
      for (JsonNode item : array) {
        if (departments.size() >= MAX_DEPARTMENTS) {
          break;
        }
        String id = DirectoryHttpConnectorSupport.textOrNull(item.get("id"));
        String name = DirectoryHttpConnectorSupport.textOrNull(item.get("name"));
        if (id == null || name == null) {
          continue;
        }
        String parentId = DirectoryHttpConnectorSupport.textOrNull(item.get("parentid"));
        Integer order = item.hasNonNull("order") ? item.get("order").asInt() : null;
        departments.add(new DirectoryDepartmentRecord(id, name, "0".equals(parentId) ? null : parentId, order));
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
    Map<String, String> deptNameById = new LinkedHashMap<>();
    for (DirectoryDepartmentRecord dept : departments) {
      deptNameById.put(dept.externalId(), dept.name());
    }
    List<String> targetDeptIds = new ArrayList<>();
    for (DirectoryDepartmentRecord dept : departments) {
      if (dept.parentExternalId() == null) {
        targetDeptIds.add(dept.externalId());
      }
    }
    if (targetDeptIds.isEmpty()) {
      targetDeptIds.add(departments.isEmpty() ? "1" : departments.getFirst().externalId());
    }
    if (sampleOnly && targetDeptIds.size() > 1) {
      targetDeptIds = List.of(targetDeptIds.getFirst());
    }

    Map<String, DirectoryUserRecord> usersById = new LinkedHashMap<>();
    for (String deptId : targetDeptIds) {
      String url =
          baseUrl
              + "/cgi-bin/user/list?access_token="
              + DirectoryHttpConnectorSupport.encodeQuery(token)
              + "&department_id="
              + DirectoryHttpConnectorSupport.encodeQuery(deptId)
              + "&fetch_child=1";
      JsonNode json = httpSupport.getJson(url, Map.of());
      ensureZeroErrcode(json, "查询企业微信成员列表失败");
      JsonNode list = json.path("userlist");
      if (!list.isArray()) {
        continue;
      }
      for (JsonNode item : list) {
        String userId = DirectoryHttpConnectorSupport.textOrNull(item.get("userid"));
        String name =
            DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "name", "name");
        if (userId == null || name == null) {
          continue;
        }
        String primaryDeptId = deptId;
        JsonNode deptArray = item.path("department");
        if (deptArray.isArray() && !deptArray.isEmpty()) {
          String firstDept = DirectoryHttpConnectorSupport.textOrNull(deptArray.get(0));
          if (firstDept != null) {
            primaryDeptId = firstDept;
          }
        }
        String deptName = deptNameById.getOrDefault(primaryDeptId, null);
        String jobTitle =
            DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "jobTitle", "position");
        String phone =
            DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "phone", "mobile");
        String email =
            DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "email", "email");
        String employeeNo =
            DirectoryHttpConnectorSupport.mappedField(item, fieldMapping, "employeeNo", "userid");
        int status = item.path("status").asInt(1);
        boolean active = status == 1 || status == 4;
        usersById.put(
            userId,
            new DirectoryUserRecord(
                userId, name, primaryDeptId, deptName, jobTitle, phone, email, employeeNo, active));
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
