package org.simplepoint.plugin.mail.rest;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.http.Response;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.mail.api.model.MailMessageStatus;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessagePageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailMessageView;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailPreviewResponse;
import org.simplepoint.plugin.mail.api.model.MailModels.MailSendRequest;
import org.simplepoint.plugin.mail.api.model.MailModels.MailStatisticsView;
import org.simplepoint.plugin.mail.api.model.MailScopeType;
import org.simplepoint.plugin.mail.api.model.MailSendSource;
import org.simplepoint.plugin.mail.api.service.MailMessageService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Authenticated REST endpoints for outbound mail dispatch and history mounted under {@code /common/mail/messages}. */
@RestController
@RequestMapping("/mail/messages")
@PreAuthorize("isAuthenticated()")
@Tag(name = "邮件发送与记录", description = "手动写信与实时预览、发送历史分页检索、统计概览及失败重发")
public class MailMessageController {

  private final MailMessageService messageService;
  private final AnnotatedTableSchemaProvider schemas;

  /**
   * Creates the mail message REST controller backed by the owning domain service.
   *
   * @param messageService mail message domain service
   */
  public MailMessageController(final MailMessageService messageService) {
    this(messageService, null);
  }

  /**
   * Creates the mail message REST controller with platform table schema support.
   *
   * @param messageService mail message domain service
   * @param detailsProvider optional platform schema generator provider
   */
  @Autowired
  public MailMessageController(
      final MailMessageService messageService,
      final ObjectProvider<DetailsProviderService> detailsProvider) {
    this.messageService = messageService;
    this.schemas =
        new AnnotatedTableSchemaProvider(
            detailsProvider == null ? null : detailsProvider.getIfAvailable());
  }

  /** Queries paginated outbound mail messages visible in the active authorization scope. */
  @GetMapping
  @Operation(summary = "分页查询邮件发送记录")
  public Response<MailMessagePageView> list(
      @RequestParam(name = "page", defaultValue = "0") final int page,
      @RequestParam(name = "size", defaultValue = "50") final int size,
      @RequestParam(name = "scopeType", required = false) final MailScopeType scopeType,
      @RequestParam(name = "sendSource", required = false) final MailSendSource sendSource,
      @RequestParam(name = "status", required = false) final MailMessageStatus status,
      @RequestParam(name = "accountCode", required = false) final String accountCode,
      @RequestParam(name = "keyword", required = false) final String keyword) {
    return Response.okay(
        messageService.listMessages(
            page, size, scopeType, sendSource, status, accountCode, keyword));
  }

  /** Queries paginated mail messages using the platform table query contract. */
  @GetMapping("/page")
  @Operation(summary = "按平台表格契约分页查询邮件发送记录")
  public Response<Page<MailMessageView>> page(
      @RequestParam final Map<String, String> filters, final Pageable pageable) {
    return Response.limit(messageService.queryPage(filters, pageable), MailMessageView.class);
  }

  /** Returns the platform table schema and capability-filtered actions for mail messages. */
  @GetMapping("/page/schema")
  @Operation(summary = "查询邮件发送记录表格结构与操作权限")
  public Response<Map<String, Object>> pageSchema() {
    Map<String, Boolean> capabilities = messageService.capabilities();
    boolean canView = Boolean.TRUE.equals(capabilities.get("view"));
    boolean canSend = Boolean.TRUE.equals(capabilities.get("send"));
    return Response.okay(
        MailTableSchemaSupport.schema(
            schemas,
            MailMessageView.class,
            button -> allowMessageButton(button.key(), canView, canSend)));
  }

  private static boolean allowMessageButton(
      final String key, final boolean canView, final boolean canSend) {
    return switch (key) {
      case "compose", "resend" -> canSend;
      case "detail" -> canView;
      default -> false;
    };
  }

  /** Returns outbound mail statistics and configuration readiness for the active scope. */
  @GetMapping("/stats")
  @Operation(summary = "查询邮件发送统计与服务就绪概览")
  public Response<MailStatisticsView> stats() {
    return Response.okay(messageService.statistics());
  }

  /** Retrieves one persisted mail message visible to the active authorization scope. */
  @GetMapping("/{id}")
  @Operation(summary = "查询邮件发送记录详情")
  public Response<MailMessageView> get(@PathVariable("id") final String id) {
    return Response.okay(messageService.getMessage(id));
  }

  /** Composes and dispatches an interactive manual email. */
  @PostMapping("/send")
  @Operation(summary = "手动发送邮件")
  public Response<MailMessageView> send(@RequestBody final MailSendRequest request) {
    return Response.okay(messageService.sendManual(request));
  }

  /** Renders a live sanitized preview for an interactive email compose request. */
  @PostMapping("/preview")
  @Operation(summary = "实时预览待发送邮件")
  public Response<MailPreviewResponse> preview(@RequestBody final MailPreviewRequest request) {
    return Response.okay(messageService.preview(request));
  }

  /** Retries sending an existing mail message visible in the active authorization scope. */
  @PostMapping("/{id}/resend")
  @Operation(summary = "重新发送指定邮件记录")
  public Response<MailMessageView> resend(@PathVariable("id") final String id) {
    return Response.okay(messageService.resend(id));
  }
}
