package org.simplepoint.plugin.common.ui.search;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.common.ui.search.GlobalSearchModels.GlobalSearchResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Global unified search endpoint mounted under {@code /common/search} for both distributed and
 * standalone deployments.
 */
@RestController
@RequestMapping("/search")
@Tag(
    name = "全局统一搜索",
    description = "按当前登录用户的租户作用域与授权边界跨规章制度、通知公告、新闻动态、通讯录、待办审批与知识库进行统一搜索")
public class GlobalSearchController {

  private final GlobalSearchService searchService;

  /** Creates the global search REST controller. */
  public GlobalSearchController(final GlobalSearchService searchService) {
    this.searchService = searchService;
  }

  /** Executes a bounded, permission-filtered global search across authorized platform domains. */
  @GetMapping
  @PreAuthorize("isAuthenticated()")
  @Operation(
      summary = "跨领域全局统一搜索",
      description = "返回当前用户有权访问且匹配的分类命中列表，单个模块不可用时自动降级跳过而不影响其他分类")
  public Response<GlobalSearchResponse> search(
      @Parameter(description = "搜索关键字") @RequestParam(name = "q", required = false)
          final String query,
      @Parameter(description = "可选分类过滤（逗号分隔：POLICY,ANNOUNCEMENT,NEWS,CONTACT,WORKFLOW,KNOWLEDGE）")
          @RequestParam(name = "types", required = false)
          final String types,
      @Parameter(description = "每个分类最大返回条数（1-10，默认 6）")
          @RequestParam(name = "limit", defaultValue = "6")
          final Integer limit) {
    return Response.okay(searchService.search(query, types, limit));
  }
}
