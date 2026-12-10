package org.simplepoint.plugin.workflow.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.workflow.api.WorkflowModelingException;
import org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology;
import org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology.Node;
import org.simplepoint.plugin.workflow.api.model.WorkflowAutomationTopology.Wait;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** Derives receipt waits from standard BPMN message catches immediately following a human task. */
final class BpmnApprovalActions {
  private static final String BPMN = BpmnDefinitionValidator.BPMN_NAMESPACE;

  private BpmnApprovalActions() {}

  static WorkflowAutomationTopology topology(Document document) {
    var approvals = new ArrayList<Node>();
    Map<String, Element> tasks = new HashMap<>();
    for (Element task : elements(document, "userTask")) {
      var id = task.getAttribute("id");
      if (id.matches("[A-Za-z0-9_.:-]{1,128}")) {
        tasks.put(id, task);
        approvals.add(new Node(id, label(task)));
      }
    }

    Set<String> messageIds = new HashSet<>();
    for (Element message : elements(document, "message")) {
      if (WorkflowAutomationTopology.RECEIPT_MESSAGE.equals(message.getAttribute("name"))) {
        messageIds.add(message.getAttribute("id"));
      }
    }
    if (messageIds.isEmpty()) {
      return new WorkflowAutomationTopology(approvals, List.of());
    }

    var flows = elements(document, "sequenceFlow");
    var waits = new ArrayList<Wait>();
    for (Element definition : elements(document, "messageEventDefinition")) {
      String reference = definition.getAttribute("messageRef").replaceFirst("^.*:", "");
      if (!messageIds.contains(reference)) {
        continue;
      }
      var wait = (Element) definition.getParentNode();
      var id = wait.getAttribute("id");
      var incoming =
          flows.stream().filter(flow -> id.equals(flow.getAttribute("targetRef"))).toList();
      var approval =
          incoming.size() == 1 ? tasks.get(incoming.getFirst().getAttribute("sourceRef")) : null;
      if (!"intermediateCatchEvent".equals(wait.getLocalName())
          || !id.matches("[A-Za-z0-9_.:-]{1,128}")
          || approval == null
          || approval.getParentNode() != wait.getParentNode()
          || wait.getElementsByTagNameNS(BPMN, "messageEventDefinition").getLength() != 1
          || "true".equals(wait.getAttributeNS(BpmnDefinitionValidator.FLOWABLE_NAMESPACE, "async"))
          || approval.getElementsByTagNameNS(BPMN, "multiInstanceLoopCharacteristics").getLength()
              > 0
          || approval.getElementsByTagNameNS(BPMN, "standardLoopCharacteristics").getLength() > 0) {
        throw new WorkflowModelingException("approvalReceiptWait", "业务回执等待节点必须紧接一个非循环审批任务", id);
      }
      waits.add(new Wait(id, label(wait), approval.getAttribute("id")));
    }
    if (waits.size() > 24) {
      throw new WorkflowModelingException("approvalReceiptWait", "流程最多配置 24 个业务回执等待节点", "");
    }
    return new WorkflowAutomationTopology(approvals, waits);
  }

  private static List<Element> elements(Document document, String tag) {
    var nodes = document.getElementsByTagNameNS(BPMN, tag);
    var result = new ArrayList<Element>(nodes.getLength());
    for (int i = 0; i < nodes.getLength(); i++) {
      result.add((Element) nodes.item(i));
    }
    return result;
  }

  private static String label(Element element) {
    var label = element.getAttribute("name");
    return label.isBlank() ? element.getAttribute("id") : label;
  }
}
