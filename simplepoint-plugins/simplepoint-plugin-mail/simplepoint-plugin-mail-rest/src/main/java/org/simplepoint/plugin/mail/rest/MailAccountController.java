package org.simplepoint.plugin.mail.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountOption;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountTestResult;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountUpsertRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailAccountView;
import org.simplepoint.plugin.mail.api.service.MailAccountService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated REST endpoints for SMTP mail account management mounted under {@code /common/system/mail/accounts}. */
@RestController
@RequestMapping("/system/mail/accounts")
@PreAuthorize("isAuthenticated()")
@Tag(name = "邮件发信账号", description = "系统级 SMTP 发信账号管理、唯一默认发信账号切换与连通性测试")
public class MailAccountController {

  private final MailAccountService accountService;

  /**
   * Creates the mail account REST controller backed by the owning domain service.
   *
   * @param accountService mail account domain service
   */
  public MailAccountController(final MailAccountService accountService) {
    this.accountService = accountService;
  }

  /** Lists all active SMTP accounts (SYSTEM administrator only). */
  @GetMapping
  @Operation(summary = "查询发信账号列表")
  public Response<List<MailAccountView>> list() {
    return Response.okay(accountService.listAccounts());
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
