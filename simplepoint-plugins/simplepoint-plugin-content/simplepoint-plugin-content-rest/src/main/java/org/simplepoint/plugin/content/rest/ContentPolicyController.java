package org.simplepoint.plugin.content.rest;

import java.util.List;
import java.util.Map;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.schema.AnnotatedTableSchemaProvider;
import org.simplepoint.plugin.content.api.model.ContentModels.AcknowledgeCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentCapabilitiesView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentReceiptSummaryView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyRepealCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyReviseCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyRevisionView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicySaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.api.service.ContentPolicyService;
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

/** REST controller for Enterprise Policies & Regulations ({@code /common/content/policies}). */
@RestController
@RequestMapping("/content/policies")
public class ContentPolicyController {

  private final ContentPolicyService service;
  private final AnnotatedTableSchemaProvider schemaProvider;

  /** Creates the policy REST controller with the policy domain service and schema details provider. */
  public ContentPolicyController(
      final ContentPolicyService service, final DetailsProviderService detailsProvider) {
    this.service = service;
    this.schemaProvider = new AnnotatedTableSchemaProvider(detailsProvider);
  }

  /** Returns server-derived policy management capabilities for the current caller. */
  @GetMapping("/capabilities")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.view')")
  public ContentCapabilitiesView capabilities() {
    return service.capabilities();
  }

  /** Returns the capability-filtered table schema and toolbar button metadata for policies. */
  @GetMapping("/schema")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.view')")
  public Map<String, Object> schema() {
    ContentCapabilitiesView caps = service.capabilities();
    return ContentTableSchemaSupport.schema(
        schemaProvider, PolicyView.class, button -> isButtonAllowed(button.key(), caps));
  }

  /** Queries a paginated list of policies matching the supplied filter parameters. */
  @GetMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.view')")
  public ContentPageView<PolicyView> page(
      @RequestParam final Map<String, String> query, final Pageable pageable) {
    return service.page(query, pageable);
  }

  /** Retrieves full details for a single policy by identifier. */
  @GetMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.view')")
  public PolicyView detail(@PathVariable("id") final String id) {
    return service.detail(id);
  }

  /** Creates a new draft policy. */
  @PostMapping
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.create')")
  public PolicyView create(@RequestBody final PolicySaveCommand command) {
    return service.create(command);
  }

  /** Updates an existing policy. */
  @PutMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.edit')")
  public PolicyView update(
      @PathVariable("id") final String id, @RequestBody final PolicySaveCommand command) {
    return service.update(id, command);
  }

  /** Submits a draft or rejected policy to its configured approval workflow. */
  @PostMapping("/{id}/submit-approval")
  @PreAuthorize(
      "hasRole('Administrator') or hasAnyAuthority('content.policies.publish','content.policies.edit')")
  public PolicyView submitForApproval(@PathVariable("id") final String id) {
    return service.submitForApproval(id);
  }

  /** Publishes a draft policy as an effective version. */
  @PostMapping("/{id}/publish")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.publish')")
  public PolicyView publish(@PathVariable("id") final String id) {
    return service.publish(id);
  }

  /** Creates and publishes a new revision of an existing policy. */
  @PostMapping("/{id}/revise")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.edit')")
  public PolicyView revise(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final PolicyReviseCommand command) {
    return service.revise(id, command);
  }

  /** Repeals an effective policy and records the repeal rationale. */
  @PostMapping("/{id}/repeal")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.manage')")
  public PolicyView repeal(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final PolicyRepealCommand command) {
    return service.repeal(id, command);
  }

  /** Records the current user's acknowledgement for the specified policy. */
  @PostMapping("/{id}/ack")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.view')")
  public PolicyView acknowledge(
      @PathVariable("id") final String id,
      @RequestBody(required = false) final AcknowledgeCommand command) {
    return service.acknowledge(id, command);
  }

  /** Lists historical revision snapshots for the specified policy. */
  @GetMapping("/{id}/revisions")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.view')")
  public List<PolicyRevisionView> revisions(@PathVariable("id") final String id) {
    return service.revisions(id);
  }

  /** Returns read and acknowledgement receipt statistics for the specified policy. */
  @GetMapping("/{id}/receipts")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.manage')")
  public ContentReceiptSummaryView receipts(@PathVariable("id") final String id) {
    return service.receipts(id);
  }

  /** Sends reminder notifications to unread/unacknowledged audience members and returns summary counts. */
  @PostMapping("/{id}/remind-unread")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.manage')")
  public Map<String, Object> remindUnread(@PathVariable("id") final String id) {
    return service.remindUnread(id);
  }

  /** Synchronizes the specified policy content to the AI knowledge base. */
  @PostMapping("/{id}/sync-knowledge")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.manage')")
  public PolicyView syncToKnowledgeBase(@PathVariable("id") final String id) {
    return service.syncToKnowledgeBase(id);
  }

  /** Deletes the specified policy. */
  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('content.policies.delete')")
  public void delete(@PathVariable("id") final String id) {
    service.delete(id);
  }

  private static boolean isButtonAllowed(
      final String buttonKey, final ContentCapabilitiesView caps) {
    return switch (buttonKey) {
      case "add" -> caps.canCreate();
      case "edit", "revise" -> caps.canEdit();
      case "publish" -> caps.canPublish();
      case "syncKnowledge", "repeal" -> caps.canManage();
      case "delete" -> caps.canDelete();
      default -> true;
    };
  }
}
