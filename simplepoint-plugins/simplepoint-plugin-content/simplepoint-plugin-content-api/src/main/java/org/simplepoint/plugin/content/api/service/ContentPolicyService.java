package org.simplepoint.plugin.content.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.content.api.model.ContentModels.AcknowledgeCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentCapabilitiesView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentReceiptSummaryView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyRepealCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyReviseCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyRevisionView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicySaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.springframework.data.domain.Pageable;

/** Enterprise Policies & Regulations domain service with multi-versioning and AI KB sync. */
public interface ContentPolicyService {

  /** Returns server-derived policy capabilities for the current caller. */
  ContentCapabilitiesView capabilities();

  /** Queries a paginated list of policies matching the supplied filter parameters. */
  ContentPageView<PolicyView> page(Map<String, String> query, Pageable pageable);

  /** Retrieves full policy details by identifier and records a read receipt when applicable. */
  PolicyView detail(String id);

  /** Creates a new draft policy. */
  PolicyView create(PolicySaveCommand command);

  /** Updates an existing policy. */
  PolicyView update(String id, PolicySaveCommand command);

  /** Submits a draft or rejected policy to its configured approval workflow. */
  PolicyView submitForApproval(String id);

  /** Publishes a draft policy as an effective version. */
  PolicyView publish(String id);

  /** Creates and publishes a new revision of an existing policy. */
  PolicyView revise(String id, PolicyReviseCommand command);

  /** Repeals an effective policy and records the repeal rationale. */
  PolicyView repeal(String id, PolicyRepealCommand command);

  /** Records the current user's acknowledgement for the specified policy. */
  PolicyView acknowledge(String id, AcknowledgeCommand command);

  /** Lists historical revision snapshots for the specified policy. */
  List<PolicyRevisionView> revisions(String id);

  /** Returns read and acknowledgement receipt statistics for the specified policy. */
  ContentReceiptSummaryView receipts(String id);

  /** Sends reminder notifications to unread/unacknowledged audience members and returns summary counts. */
  Map<String, Object> remindUnread(String id);

  /** Synchronizes the specified policy content to the AI knowledge base. */
  PolicyView syncToKnowledgeBase(String id);

  /** Deletes the specified policy. */
  void delete(String id);
}
