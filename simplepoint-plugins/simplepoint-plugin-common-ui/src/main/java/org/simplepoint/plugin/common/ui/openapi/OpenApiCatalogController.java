package org.simplepoint.plugin.common.ui.openapi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.common.ui.openapi.OpenApiCatalogModels.OpenApiCatalogView;
import org.simplepoint.plugin.common.ui.openapi.OpenApiCatalogModels.OpenApiControllerGroupSummary;
import org.simplepoint.plugin.common.ui.openapi.OpenApiCatalogModels.OpenApiServiceContract;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Exposes the canonical OpenAPI 3.1 platform contract directory alongside a bounded runtime
 * summary of active REST controllers mounted in the current host.
 */
@RestController
@RequestMapping("/openapi/catalog")
@Tag(
    name = "OpenAPI 3.1 契约目录",
    description = "汇聚平台核心微服务的 OpenAPI 3.1 规范入口、Swagger UI 路径及当前宿主实时接口分组摘要")
public class OpenApiCatalogController {

  private static final String OPENAPI_VERSION = "3.1.0";
  private static final String SWAGGER_UI_PATH = "/swagger-ui.html";
  private static final int MAX_ACTIVE_GROUPS = 100;
  private static final int MAX_ACTIVE_TAGS = 120;
  private static final int MAX_SERVICE_TAGS = 64;

  private static final List<ServiceTemplate> CANONICAL_SERVICES =
      List.of(
          new ServiceTemplate(
              "common",
              "Common Platform Service",
              "核心公共服务（身份权限、租户组织、通讯录、考勤、发票、企业内容、通知、Webhook 与统一搜索）",
              "/common/v3/api-docs",
              SWAGGER_UI_PATH,
              "/common",
              List.of(
                  "身份与权限",
                  "租户与组织",
                  "企业通讯录",
                  "企业内容中心",
                  "出站 Webhook 订阅中心",
                  "全局统一搜索",
                  "OpenAPI 3.1 契约目录")),
          new ServiceTemplate(
              "ai",
              "AI Platform Service",
              "AI 平台服务（智能体编排、技能中心、知识库 RAG、模型路由、MCP 运行时与计费）",
              "/ai/v3/api-docs",
              SWAGGER_UI_PATH,
              "/ai",
              List.of("AI 智能体", "知识库与检索", "模型接入", "MCP 运行时", "对话审计与计费")),
          new ServiceTemplate(
              "app",
              "Application Platform Service",
              "低代码应用平台（应用管理、表单设计器、发布快照、动态数据与经营分析驾驶舱）",
              "/app/v3/api-docs",
              SWAGGER_UI_PATH,
              "/app",
              List.of("应用管理", "表单设计器", "运行时数据", "经营分析驾驶舱")),
          new ServiceTemplate(
              "dna",
              "Data Platform Service",
              "数据平台服务（数据源连接、元数据采集、数据建模、联邦 SQL 引擎与数据治理）",
              "/dna/v3/api-docs",
              SWAGGER_UI_PATH,
              "/dna",
              List.of("数据源管理", "数据建模", "联邦 SQL 查询", "数据质量与资产")),
          new ServiceTemplate(
              "workflow",
              "Workflow Engine Service",
              "工作流引擎服务（BPMN 建模与发布、审批中心、待办任务与流程实例）",
              "/workflow/v3/api-docs",
              SWAGGER_UI_PATH,
              "/workflow",
              List.of("流程建模", "审批中心", "待办任务", "流程实例")),
          new ServiceTemplate(
              "scheduler",
              "Distributed Scheduler Service",
              "分布式调度服务（Cron/一次性定时任务、执行日志与回调编排）",
              "/scheduler/v3/api-docs",
              SWAGGER_UI_PATH,
              "/scheduler",
              List.of("定时任务管理", "调度执行日志")),
          new ServiceTemplate(
              "auditing",
              "Monitoring & Auditing Service",
              "监控审计服务（登录与错误审计、授权变更日志、限流策略、Redis 与基础设施运维驾驶舱）",
              "/auditing/v3/api-docs",
              SWAGGER_UI_PATH,
              "/auditing",
              List.of("登录与错误审计", "限流治理", "基础设施运维驾驶舱")),
          new ServiceTemplate(
              "authorization",
              "OAuth 2.1 / OIDC Authorization Service",
              "统一认证授权中心（OAuth 2.1/OIDC 协议、MFA、外部 IdP 联邦登录与会话安全）",
              "/authorization/v3/api-docs",
              SWAGGER_UI_PATH,
              "/oauth2",
              List.of("OAuth 2.1 / OIDC", "会话与 MFA", "外部身份联邦")),
          new ServiceTemplate(
              "standalone",
              "Standalone Aggregated Host",
              "单进程聚合部署宿主（汇聚全部已启用平台模块的统一 OpenAPI 3.1 契约文档）",
              "/v3/api-docs",
              SWAGGER_UI_PATH,
              "/",
              List.of("聚合平台契约")));

  private final ObjectProvider<RequestMappingHandlerMapping> handlerMappings;
  private final @Nullable Environment environment;

  /** Creates the OpenAPI contract catalog controller. */
  @Autowired
  public OpenApiCatalogController(
      final ObjectProvider<RequestMappingHandlerMapping> handlerMappings,
      @Autowired(required = false) @Nullable final Environment environment) {
    this.handlerMappings = handlerMappings;
    this.environment = environment;
  }

  /** Returns the canonical OpenAPI 3.1 service catalog and active host REST controller summary. */
  @GetMapping
  @PreAuthorize("isAuthenticated()")
  @Operation(
      summary = "查询平台 OpenAPI 3.1 契约目录与活跃接口摘要",
      description = "返回平台 9 个标准服务的 OpenAPI 3.1 规范地址、Swagger UI 路径、接口数量、标签目录及当前宿主实时路由分组")
  public Response<OpenApiCatalogView> catalog() {
    final String activeService = resolveActiveService();
    final boolean isStandalone = "standalone".equals(activeService);
    final String activeSpecPath = resolveActiveSpecPath(activeService);

    Map<Class<?>, ControllerAccumulator> controllers = new LinkedHashMap<>();
    Set<String> seenHandlers = new LinkedHashSet<>();

    if (handlerMappings != null) {
      handlerMappings
          .orderedStream()
          .forEach(
              mapping -> {
                Map<RequestMappingInfo, HandlerMethod> methods = mapping.getHandlerMethods();
                if (methods == null || methods.isEmpty()) {
                  return;
                }
                for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : methods.entrySet()) {
                  HandlerMethod handler = entry.getValue();
                  RequestMappingInfo info = entry.getKey();
                  if (handler == null || info == null) {
                    continue;
                  }
                  Class<?> controllerType = ClassUtils.getUserClass(handler.getBeanType());
                  if (isFrameworkInternalController(controllerType)) {
                    continue;
                  }
                  Set<String> patterns = info.getPatternValues();
                  if (patterns.isEmpty()) {
                    continue;
                  }
                  Set<RequestMethod> httpMethods = info.getMethodsCondition().getMethods();
                  String dedupeKey =
                      controllerType.getName()
                          + "#"
                          + handler.getMethod().getName()
                          + ":"
                          + new TreeSet<>(patterns)
                          + ":"
                          + httpMethods;
                  if (!seenHandlers.add(dedupeKey)) {
                    continue;
                  }
                  ControllerAccumulator acc =
                      controllers.computeIfAbsent(
                          controllerType,
                          type -> new ControllerAccumulator(type, resolveTag(type)));
                  acc.record(patterns, httpMethods);
                }
              });
    }

    int activeEndpointCount = 0;
    Set<String> activeTags = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    Map<String, Integer> serviceCounts = new LinkedHashMap<>();
    Map<String, Set<String>> serviceTags = new LinkedHashMap<>();
    List<OpenApiControllerGroupSummary> groups = new ArrayList<>(controllers.size());

    for (ControllerAccumulator acc : controllers.values()) {
      String basePath = acc.basePath();
      String inferredService = inferService(basePath, activeService);
      int count = acc.endpointCount();
      activeEndpointCount += count;
      activeTags.add(acc.tag());
      serviceCounts.merge(inferredService, count, Integer::sum);
      serviceTags
          .computeIfAbsent(inferredService, ignored -> new TreeSet<>(String.CASE_INSENSITIVE_ORDER))
          .add(acc.tag());
      groups.add(
          new OpenApiControllerGroupSummary(
              inferredService,
              acc.tag(),
              acc.controllerType().getSimpleName(),
              basePath,
              count,
              List.copyOf(acc.methods())));
    }

    groups.sort(
        Comparator.comparing(OpenApiControllerGroupSummary::service)
            .thenComparing(OpenApiControllerGroupSummary::basePath)
            .thenComparing(OpenApiControllerGroupSummary::controller));
    List<OpenApiControllerGroupSummary> boundedGroups =
        groups.size() <= MAX_ACTIVE_GROUPS ? List.copyOf(groups) : List.copyOf(groups.subList(0, MAX_ACTIVE_GROUPS));
    List<String> boundedActiveTags = capList(activeTags, MAX_ACTIVE_TAGS);

    List<OpenApiServiceContract> services = new ArrayList<>(CANONICAL_SERVICES.size());
    for (ServiceTemplate template : CANONICAL_SERVICES) {
      boolean isStandaloneEntry = "standalone".equals(template.service());
      int liveCount =
          isStandaloneEntry
              ? (isStandalone ? activeEndpointCount : 0)
              : serviceCounts.getOrDefault(template.service(), 0);
      boolean activeInHost =
          template.service().equals(activeService) || liveCount > 0;
      List<String> tags;
      if (isStandaloneEntry && isStandalone && !boundedActiveTags.isEmpty()) {
        tags = capList(activeTags, MAX_SERVICE_TAGS);
      } else {
        Set<String> liveTags = serviceTags.get(template.service());
        tags =
            liveTags != null && !liveTags.isEmpty()
                ? capList(liveTags, MAX_SERVICE_TAGS)
                : template.defaultTags();
      }
      services.add(
          new OpenApiServiceContract(
              template.service(),
              template.title(),
              template.description(),
              OPENAPI_VERSION,
              template.service().equals(activeService) ? activeSpecPath : template.specPath(),
              template.swaggerUiPath(),
              template.routePrefix(),
              activeInHost,
              liveCount,
              tags));
    }

    return Response.okay(
        new OpenApiCatalogView(
            OPENAPI_VERSION,
            activeService,
            activeSpecPath,
            SWAGGER_UI_PATH,
            activeEndpointCount,
            controllers.size(),
            boundedActiveTags,
            boundedGroups,
            List.copyOf(services)));
  }

  private String resolveActiveService() {
    String raw =
        environment == null ? null : environment.getProperty("spring.application.name", "common");
    if (raw == null || raw.isBlank()) {
      return "common";
    }
    String normalized = raw.trim().toLowerCase(Locale.ROOT);
    if (normalized.contains("standalone")) {
      return "standalone";
    }
    if (normalized.startsWith("simplepoint-service-")) {
      return normalized.substring("simplepoint-service-".length());
    }
    if (normalized.startsWith("simplepoint-")) {
      return normalized.substring("simplepoint-".length());
    }
    return normalized;
  }

  private String resolveActiveSpecPath(final String activeService) {
    String configured =
        environment == null ? null : environment.getProperty("springdoc.api-docs.path");
    if (configured != null && !configured.isBlank()) {
      return configured.trim();
    }
    return "standalone".equals(activeService)
        ? "/v3/api-docs"
        : "/" + activeService + "/v3/api-docs";
  }

  private static String inferService(final String basePath, final String fallbackService) {
    if (basePath.startsWith("/common")) {
      return "common";
    }
    if (basePath.startsWith("/ai")) {
      return "ai";
    }
    if (basePath.startsWith("/app")) {
      return "app";
    }
    if (basePath.startsWith("/dna")) {
      return "dna";
    }
    if (basePath.startsWith("/workflow")) {
      return "workflow";
    }
    if (basePath.startsWith("/scheduler")) {
      return "scheduler";
    }
    if (basePath.startsWith("/auditing") || basePath.startsWith("/audit") || basePath.startsWith("/infra")) {
      return "auditing";
    }
    if (basePath.startsWith("/oauth2")
        || basePath.startsWith("/authorization")
        || basePath.startsWith("/.well-known")
        || basePath.startsWith("/login")
        || basePath.startsWith("/connect")) {
      return "authorization";
    }
    return "standalone".equals(fallbackService) ? "common" : fallbackService;
  }

  private static boolean isFrameworkInternalController(final Class<?> type) {
    String name = type.getName();
    return name.startsWith("org.springdoc.")
        || name.startsWith("org.springframework.boot.autoconfigure.web.servlet.error.")
        || name.startsWith("org.springframework.boot.webmvc.autoconfigure.error.")
        || name.startsWith("org.springframework.boot.actuate.");
  }

  private static String resolveTag(final Class<?> controllerType) {
    Tag tag = AnnotatedElementUtils.findMergedAnnotation(controllerType, Tag.class);
    if (tag != null && tag.name() != null && !tag.name().isBlank()) {
      return tag.name().trim();
    }
    return controllerType.getSimpleName();
  }

  private static List<String> capList(final Set<String> source, final int maxSize) {
    if (source.size() <= maxSize) {
      return List.copyOf(source);
    }
    List<String> out = new ArrayList<>(maxSize);
    for (String item : source) {
      out.add(item);
      if (out.size() >= maxSize) {
        break;
      }
    }
    return List.copyOf(out);
  }

  private static String literalBasePath(final String pattern) {
    if (pattern == null || pattern.isBlank()) {
      return "/";
    }
    String normalized = pattern.trim();
    int variableIdx = normalized.indexOf('{');
    if (variableIdx >= 0) {
      normalized = normalized.substring(0, variableIdx);
    }
    int wildcardIdx = normalized.indexOf('*');
    if (wildcardIdx >= 0) {
      normalized = normalized.substring(0, wildcardIdx);
    }
    while (normalized.length() > 1 && normalized.endsWith("/")) {
      normalized = normalized.substring(0, normalized.length() - 1);
    }
    return normalized.isEmpty() ? "/" : normalized;
  }

  private static final class ControllerAccumulator {
    private final Class<?> controllerType;
    private final String tag;
    private final Set<String> methods = new TreeSet<>();
    private @Nullable String shortestBasePath;
    private int endpointCount;

    ControllerAccumulator(final Class<?> controllerType, final String tag) {
      this.controllerType = controllerType;
      this.tag = tag;
    }

    void record(final Set<String> patterns, final Set<RequestMethod> httpMethods) {
      int methodFactor = httpMethods == null || httpMethods.isEmpty() ? 1 : httpMethods.size();
      endpointCount += patterns.size() * methodFactor;
      if (httpMethods == null || httpMethods.isEmpty()) {
        methods.add("ANY");
      } else {
        for (RequestMethod method : httpMethods) {
          methods.add(method.name());
        }
      }
      for (String pattern : patterns) {
        String candidate = literalBasePath(pattern);
        if (shortestBasePath == null
            || candidate.length() < shortestBasePath.length()
            || (candidate.length() == shortestBasePath.length()
                && candidate.compareTo(shortestBasePath) < 0)) {
          shortestBasePath = candidate;
        }
      }
    }

    Class<?> controllerType() {
      return controllerType;
    }

    String tag() {
      return tag;
    }

    int endpointCount() {
      return endpointCount;
    }

    Set<String> methods() {
      return methods;
    }

    String basePath() {
      return shortestBasePath == null ? "/" : shortestBasePath;
    }
  }

  private record ServiceTemplate(
      String service,
      String title,
      String description,
      String specPath,
      String swaggerUiPath,
      String routePrefix,
      List<String> defaultTags) {}
}
