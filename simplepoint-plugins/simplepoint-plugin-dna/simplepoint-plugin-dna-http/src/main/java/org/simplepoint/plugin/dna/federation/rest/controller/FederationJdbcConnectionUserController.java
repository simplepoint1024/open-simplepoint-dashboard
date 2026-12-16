package org.simplepoint.plugin.dna.federation.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.base.controller.BaseController;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.utils.StringUtil;
import org.simplepoint.dna.http.DnaHttpErrors;
import org.simplepoint.plugin.dna.federation.api.constants.DnaFederationPaths;
import org.simplepoint.plugin.dna.federation.api.entity.FederationJdbcConnectionUser;
import org.simplepoint.plugin.dna.federation.api.pojo.dto.FederationJdbcUserDataSourceAssignDto;
import org.simplepoint.plugin.dna.federation.api.service.FederationJdbcAccessTokenService;
import org.simplepoint.plugin.dna.federation.api.service.FederationJdbcConnectionUserService;
import org.simplepoint.plugin.dna.federation.api.vo.FederationJdbcUserDataSourceItemVo;
import org.simplepoint.plugin.dna.federation.api.vo.FederationJdbcUserOptionVo;
import org.simplepoint.plugin.dna.federation.service.support.FederationJdbcSocketServer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** JDBC connection-user maintenance endpoints. */
@RestController
@RequestMapping({DnaFederationPaths.JDBC_USERS, DnaFederationPaths.PLATFORM_JDBC_USERS})
@Tag(name = "JDBC连接用户管理", description = "用于维护 DNA JDBC 驱动可连接的系统用户、访问令牌与驱动分发")
public class FederationJdbcConnectionUserController
    extends BaseController<
        FederationJdbcConnectionUserService, FederationJdbcConnectionUser, String> {

  private static final String DRIVER_CLASSPATH =
      "META-INF/simplepoint/dna-jdbc-driver/simplepoint-dna-jdbc-driver-standalone.jar";

  private final FederationJdbcAccessTokenService tokenService;

  private final FederationJdbcSocketServer socketServer;

  /** Backward-compatible 1-arg constructor for unit tests. */
  public FederationJdbcConnectionUserController(final FederationJdbcConnectionUserService service) {
    this(service, null, null);
  }

  /** Creates a JDBC connection-user controller with token and driver distribution support. */
  @Autowired
  public FederationJdbcConnectionUserController(
      final FederationJdbcConnectionUserService service,
      @Autowired(required = false) final FederationJdbcAccessTokenService tokenService,
      @Autowired(required = false) final FederationJdbcSocketServer socketServer) {
    super(service);
    this.tokenService = tokenService;
    this.socketServer = socketServer;
  }

  /**
   * Pages JDBC connection-user grants.
   *
   * @param attributes query filters
   * @param pageable pageable
   * @return paged grants
   */
  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  @Operation(summary = "分页查询 JDBC 连接用户", description = "根据条件分页查询 DNA JDBC 连接用户授权配置")
  public Response<Page<FederationJdbcConnectionUser>> limit(
      @RequestParam final Map<String, String> attributes, final Pageable pageable) {
    return limit(service.limit(attributes, pageable), FederationJdbcConnectionUser.class);
  }

  @Override
  @GetMapping("/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  public Response<Map<String, Object>> schema() {
    return super.schema();
  }

  /** A bounded picker for creating grants; it never lists the whole user directory. */
  @GetMapping("/user-options")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.create')")
  public Response<Page<FederationJdbcUserOptionVo>> userOptions(
      @RequestParam(name = "keyword", required = false) final String keyword,
      final Pageable pageable) {
    return ok(service.searchUserOptions(keyword, pageable));
  }

  /**
   * Pages datasource options for one-user multi-datasource assignment.
   *
   * @param attributes query filters
   * @param pageable pageable
   * @return paged datasource items
   */
  @GetMapping("/items")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  @Operation(summary = "分页查询可分配数据源", description = "返回 JDBC 连接用户授权页左侧可分配的数据源分页")
  public Response<Page<FederationJdbcUserDataSourceItemVo>> items(
      @RequestParam final Map<String, String> attributes, final Pageable pageable) {
    return ok(service.dataSourceItems(attributes, pageable));
  }

  /** Describes the available datasource picker using its owning service contract. */
  @GetMapping("/items/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  public Response<Object> itemsSchema() {
    return ok(service.dataSourceItemsSchema());
  }

  /** The assigned pane is a grant read model with its own honest query and field policy. */
  @GetMapping("/assigned")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  public Response<Page<FederationJdbcConnectionUser>> assigned(
      @RequestParam("userId") String userId,
      @RequestParam Map<String, String> attributes,
      Pageable pageable) {
    return limit(
        service.assignedDataSources(userId, attributes, pageable),
        FederationJdbcConnectionUser.class);
  }

  /** Describes existing grants with the standard authorized resource schema. */
  @GetMapping("/assigned/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  public Response<Map<String, Object>> assignedSchema() {
    return super.schema();
  }

  /**
   * Returns datasource items for the supplied ids.
   *
   * @param dataSourceIds datasource ids
   * @return datasource items
   */
  @PostMapping("/selected-items")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  @Operation(summary = "查询已选数据源明细", description = "根据数据源 ID 列表返回 JDBC 用户授权页右侧需要展示的数据源明细")
  public Response<Collection<FederationJdbcUserDataSourceItemVo>> selectedItems(
      @RequestBody final List<String> dataSourceIds) {
    return ok(service.selectedDataSourceItems(dataSourceIds));
  }

  /**
   * Returns datasource ids currently authorized for a user.
   *
   * @param userId user id
   * @return datasource ids
   */
  @GetMapping("/authorized")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  @Operation(summary = "查询用户已授权数据源", description = "根据系统用户 ID 查询已授权的数据源 ID 列表")
  public Response<Collection<String>> authorized(@RequestParam("userId") final String userId) {
    return ok(service.authorized(userId));
  }

  /**
   * Returns enabled grants with their operation permissions for a user.
   *
   * @param userId user id
   * @return enabled grants
   */
  @GetMapping("/grants")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  @Operation(summary = "查询用户授权详情", description = "根据系统用户 ID 查询启用的授权记录（含操作权限）")
  public Response<Collection<FederationJdbcConnectionUser>> grants(
      @RequestParam("userId") final String userId) {
    return ok(service.enabledGrants(userId));
  }

  /**
   * Updates the operation permissions of an existing grant.
   *
   * @param grantId grant id
   * @param permissions new set of operation permission codes (METADATA / QUERY / EXPLAIN / DDL /
   *     DML)
   * @return updated grant
   */
  @PutMapping("/permissions")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.edit')")
  @Operation(summary = "修改授权操作权限", description = "修改单条 JDBC 连接用户授权记录的操作权限集合")
  public Response<?> updatePermissions(
      @RequestParam("grantId") final String grantId, @RequestBody final Set<String> permissions) {
    try {
      return ok(service.updateOperationPermissions(grantId, permissions));
    } catch (IllegalArgumentException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /**
   * Authorizes datasources for a user.
   *
   * @param dto datasource assignment payload
   * @return created or existing grants
   */
  @PostMapping("/authorize")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.edit') or"
          + " hasAuthority('dna.federation.jdbc-users.create')")
  @Operation(summary = "批量授权用户数据源", description = "为一个系统用户批量分配可访问的 DNA 数据源")
  public Response<?> authorize(@RequestBody final FederationJdbcUserDataSourceAssignDto dto) {
    try {
      return ok(service.authorize(dto));
    } catch (IllegalArgumentException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /**
   * Removes datasource authorization for a user.
   *
   * @param dto datasource assignment payload
   * @return empty response
   */
  @PostMapping("/unauthorized")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.edit') or"
          + " hasAuthority('dna.federation.jdbc-users.delete')")
  @Operation(summary = "批量取消用户数据源授权", description = "为一个系统用户批量移除 DNA 数据源访问授权")
  public Response<?> unauthorized(@RequestBody final FederationJdbcUserDataSourceAssignDto dto) {
    try {
      service.unauthorized(dto);
      return ok(true);
    } catch (IllegalArgumentException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /**
   * Creates a JDBC connection-user grant.
   *
   * @param data grant
   * @return created grant
   */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.create')")
  @Operation(summary = "新增 JDBC 连接用户", description = "新增一个 DNA JDBC 驱动连接授权配置")
  public Response<?> add(@RequestBody final FederationJdbcConnectionUser data) {
    try {
      return ok(service.create(data));
    } catch (IllegalArgumentException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /**
   * Updates a JDBC connection-user grant.
   *
   * @param data grant
   * @return updated grant
   */
  @PutMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.edit')")
  @Operation(summary = "修改 JDBC 连接用户", description = "修改一个已存在的 DNA JDBC 驱动连接授权配置")
  public Response<?> modify(@RequestBody final FederationJdbcConnectionUser data) {
    try {
      return ok(service.modifyById(data));
    } catch (IllegalArgumentException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /**
   * Deletes JDBC connection-user grants.
   *
   * @param ids comma-separated ids
   * @return deleted ids
   */
  @DeleteMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.delete')")
  @Operation(summary = "删除 JDBC 连接用户", description = "根据 ID 集合删除 DNA JDBC 驱动连接授权配置")
  public Response<?> remove(@RequestParam("ids") final String ids) {
    try {
      Set<String> idSet = StringUtil.stringToSet(ids);
      service.removeByIds(idSet);
      return ok(idSet);
    } catch (IllegalArgumentException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /** Returns DNA JDBC driver distribution metadata and live socket endpoint info. */
  @GetMapping("/driver-info")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  @Operation(summary = "查询 DNA JDBC 驱动信息", description = "返回驱动类名、连接地址模板、Socket 端口与下载可用性")
  public Response<?> driverInfo(final HttpServletRequest request) {
    Resource jarResource = new ClassPathResource(DRIVER_CLASSPATH);
    long sizeBytes = 0L;
    boolean available = jarResource.exists();
    if (available) {
      try {
        sizeBytes = jarResource.contentLength();
      } catch (IOException ignored) {
        sizeBytes = 0L;
      }
    }
    String host = request == null || request.getServerName() == null ? "localhost" : request.getServerName();
    int port = socketServer == null ? 15432 : socketServer.getPort();
    boolean ssl = socketServer != null && socketServer.isSslEnabled();
    boolean enabled = socketServer == null || socketServer.isEnabled();
    String version = getClass().getPackage().getImplementationVersion();
    Map<String, Object> info = new LinkedHashMap<>();
    info.put("driverClassName", "org.simplepoint.plugin.dna.jdbc.driver.DnaJdbcDriver");
    info.put("artifactName", "simplepoint-dna-jdbc-driver-standalone.jar");
    info.put("version", version == null ? "1.0.0" : version);
    info.put("socketEnabled", enabled);
    info.put("host", host);
    info.put("port", port);
    info.put("sslEnabled", ssl);
    info.put("downloadAvailable", available);
    info.put("jarSizeBytes", sizeBytes);
    info.put(
        "urlTemplate",
        "jdbc:simplepoint:dna://" + host + ":" + port + "?catalogCode={catalogCode}" + (ssl ? "&ssl=true" : ""));
    info.put(
        "tokenUrlTemplate",
        "jdbc:simplepoint:dna://"
            + host
            + ":"
            + port
            + "?catalogCode={catalogCode}&token={accessToken}"
            + (ssl ? "&ssl=true" : ""));
    return ok(info);
  }

  /** Downloads the standalone DNA JDBC driver JAR for DataGrip, DBeaver, BI tools, and Java apps. */
  @GetMapping("/driver-download")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  @Operation(summary = "下载 DNA JDBC 驱动包", description = "下载独立运行的 DNA JDBC Standalone JAR")
  public ResponseEntity<Resource> driverDownload() {
    Resource jarResource = new ClassPathResource(DRIVER_CLASSPATH);
    if (!jarResource.exists()) {
      return ResponseEntity.notFound().build();
    }
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=\"simplepoint-dna-jdbc-driver-standalone.jar\"")
        .contentType(MediaType.parseMediaType("application/java-archive"))
        .body(jarResource);
  }

  /** Lists active personal JDBC access tokens. */
  @GetMapping("/tokens")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.view')")
  @Operation(summary = "查询 JDBC 访问令牌列表", description = "查看已签发的 DNA JDBC 个人访问令牌（不含明文）")
  public Response<?> listTokens(
      @RequestParam(name = "userId", required = false) final String userId) {
    if (tokenService == null) {
      return ok(List.of());
    }
    try {
      return ok(tokenService.listTokens(userId));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /** Creates a new personal JDBC access token (raw token is returned once). */
  @PostMapping("/tokens")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.create') or"
          + " hasAuthority('dna.federation.jdbc-users.edit')")
  @Operation(summary = "创建 JDBC 访问令牌", description = "签发用于 BI/IDE/程序连接的 DNA JDBC 令牌，明文仅展示一次")
  public Response<?> createToken(
      @RequestBody final FederationJdbcAccessTokenService.CreateTokenRequest request) {
    if (tokenService == null) {
      return badRequest("令牌服务未启用");
    }
    try {
      return ok(tokenService.createToken(request));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return badRequest(ex.getMessage());
    }
  }

  /** Revokes an existing personal JDBC access token. */
  @DeleteMapping("/tokens/{id}")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('dna.federation.jdbc-users.delete') or"
          + " hasAuthority('dna.federation.jdbc-users.edit')")
  @Operation(summary = "吊销 JDBC 访问令牌", description = "立即禁用并吊销指定的 DNA JDBC 访问令牌")
  public Response<?> revokeToken(@PathVariable("id") final String id) {
    if (tokenService == null) {
      return badRequest("令牌服务未启用");
    }
    try {
      tokenService.revokeToken(id);
      return ok(Map.of("id", id, "revoked", true));
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return badRequest(ex.getMessage());
    }
  }

  private static Response<Map<String, String>> badRequest(final String message) {
    return DnaHttpErrors.badRequest(message);
  }
}
