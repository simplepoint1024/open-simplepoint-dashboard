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

  ContentCapabilitiesView capabilities();

  ContentPageView<PolicyView> page(Map<String, String> query, Pageable pageable);

  PolicyView detail(String id);

  PolicyView create(PolicySaveCommand command);

  PolicyView update(String id, PolicySaveCommand command);

  PolicyView publish(String id);

  PolicyView revise(String id, PolicyReviseCommand command);

  PolicyView repeal(String id, PolicyRepealCommand command);

  PolicyView acknowledge(String id, AcknowledgeCommand command);

  List<PolicyRevisionView> revisions(String id);

  ContentReceiptSummaryView receipts(String id);

  PolicyView syncToKnowledgeBase(String id);

  void delete(String id);
}
