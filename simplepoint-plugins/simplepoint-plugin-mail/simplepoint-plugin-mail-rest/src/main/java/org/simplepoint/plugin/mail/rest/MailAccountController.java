package org.simplepoint.plugin.mail.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountOption;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestResult;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountView;
import org.simplepoint.plugin.mail.api.service.MailAccountService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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

/** Authenticated REST endpoints for SMTP mail account management mounted under {@code /common/system/mail/accounts}. */
@RestController
@RequestMapping("/system/mail/accounts")
@PreAuthorize("isAuthenticated()")
@Tag(name = "邮件发信账号", description = "系统级 SMTP 发信账号管理、唯一默认发信账号切换与连通性测试")
public class MailAccountController {

  private final MailAccountService accountService;
  private final AnnotatedTableSchemaProvider schemas;

  /**
   * Creates the mail account REST controller backed by the owning domain service.
   *
   * @param accountService mail account domain service
   */
  public MailAccountController(final MailAccountService accountService) {
    this(accountService, null);
  }

  /**
   * Creates the mail account REST controller with platform table schema support.
   *
   * @param accountService mail account domain service
   * @param detailsProvider optional platform schema generator provider
   */
  @Autowired
  public MailAccountController(
      final MailAccountService accountService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.accountService = accountService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Lists all active SMTP accounts (SYSTEM administrator only). */
  @GetMapping
  @Operation(summary = "查询发信账号列表")
  public Response<List<MailAccountView>> list() {
    return Response.okay(accountService.listAccounts());
  }

  /** Queries paginated SMTP accounts using the platform table query contract. */
  @GetMapping("/page")
  @Operation(summary = "按平台表格契约分页查询发信账号")
  public Response<Page<MailAccountView>> page(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.limit(accountService.queryPage(filters, pageable), MailAccountView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for mail accounts. */
  @GetMapping("/page/schema")
  @Operation(summary = "查询发信账号表格结构与操作权限")
  public Response<Map<String, Object>> pageSchema() {
    Map<String, Boolean> capabilities = accountService.capabilities();
    boolean canManage = Boolean.TRUE.equals(capabilities.get("manage"));
    boolean canTest = Boolean.TRUE.equals(capabilities.get("test"));
    return Response.okay(
        MailTableSchemaSupport.schema(
            schemas,
            MailAccountView.class,
            button -> allowAccountButton(button.key(), canManage, canTest)));
  }

  private static boolean allowAccountButton(
      final String key, final boolean canManage, final boolean canTest) {
    return switch (key) {
      case "add", "edit", "setDefault", "delete" -> canManage;
      case "test" -> canTest;
      default -> false;
    };
  }

  /** Lists safe enabled sender options for authorized SYSTEM, PLATFORM, and TENANT users. */
  @GetMapping("/options")
  @Operation(summary = "查询可选发信账号选项（脱敏）")
  public Response<List<MailAccountOption>> options() {
    return Response.okay(accountService.listAccountOptions());
  }

  /** Retrieves details for one SMTP account (SYSTEM administrator only). */
  @GetMapping("/{id}")
  @Operation(summary = "查询发信账号详情")
  public Response<MailAccountView> get(@PathVariable("id") final String id) {
    return Response.okay(accountService.getAccount(id));
  }

  /** Creates a new SMTP account (SYSTEM administrator only). */
  @PostMapping
  @Operation(summary = "创建发信账号")
  public Response<MailAccountView> create(@RequestBody final MailAccountUpsertRequest request) {
    return Response.okay(accountService.createAccount(request));
  }

  /** Updates an existing SMTP account (SYSTEM administrator only). */
  @PutMapping("/{id}")
  @Operation(summary = "更新发信账号")
  public Response<MailAccountView> update(
      @PathVariable("id") final String id, @RequestBody final MailAccountUpsertRequest request) {
    return Response.okay(accountService.updateAccount(id, request));
  }

  /** Soft-deletes an SMTP account (SYSTEM administrator only). */
  @DeleteMapping("/{id}")
  @Operation(summary = "删除发信账号")
  public Response<Void> delete(@PathVariable("id") final String id) {
    accountService.deleteAccount(id);
    return Response.okay(null);
  }

  /** Atomically designates an enabled account as the unique default sender. */
  @PostMapping("/{id}/default")
  @Operation(summary = "设为唯一默认发信账号")
  public Response<MailAccountView> setDefault(@PathVariable("id") final String id) {
    return Response.okay(accountService.setDefault(id));
  }

  /** Verifies SMTP connectivity and optionally sends a verification test email. */
  @PostMapping("/{id}/test")
  @Operation(summary = "测试发信账号连接或发送测试邮件")
  public Response<MailAccountTestResult> test(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final MailAccountTestRequest request) {
    return Response.okay(accountService.testAccount(id, request));
  }
}
