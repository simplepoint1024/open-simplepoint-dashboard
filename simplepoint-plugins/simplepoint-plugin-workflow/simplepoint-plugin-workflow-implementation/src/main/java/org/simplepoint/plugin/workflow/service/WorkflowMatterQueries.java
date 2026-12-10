package org.simplepoint.plugin.workflow.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CommonAbstractCriteria;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.workflow.api.constants.WorkflowResourceCodes;
import org.simplepoint.plugin.workflow.api.model.WorkflowMatter;
import org.simplepoint.plugin.workflow.api.model.WorkflowModels.PageResult;
import org.simplepoint.plugin.workflow.api.model.WorkflowStartOption;
import org.simplepoint.plugin.workflow.directory.WorkflowMemberLabelReader;
import org.simplepoint.plugin.workflow.entity.WorkflowInstanceWatcherEntity;
import org.simplepoint.plugin.workflow.entity.WorkflowMatterReadModel;
import org.simplepoint.plugin.workflow.entity.WorkflowStartableReadModel;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Starter/copied matters and the separately authorized manager view share one query contract. */
@Service
public class WorkflowMatterQueries {
  private final EntityManager em;
  private final WorkflowMemberLabelReader labels;

  /** Creates the tenant- and actor-scoped matter adapter. */
  public WorkflowMatterQueries(EntityManager em, WorkflowMemberLabelReader labels) {
    this.em = em;
    this.labels = labels;
  }

  /** Starting work does not require access to the workflow designer/drafts. */
  @Transactional(readOnly = true)
  public PageResult<WorkflowStartOption> startable(Map<String, String> filters, Pageable page) {
    WorkflowAccess.requireAuthority(WorkflowResourceCodes.INSTANCES_START);
    final String tenant = WorkflowAccess.tenantId();
    WorkflowAccess.userId();
    return WorkflowReadPages.query(
        em,
        WorkflowStartableReadModel.class,
        WorkflowStartOption.class,
        filters,
        page,
        "name",
        Set.of("name", "category", "description"),
        (cb, query, root) -> cb.equal(root.get("tenantId"), tenant),
        WorkflowMatterQueries::startOption);
  }

  /** Selected-value hydration is bounded and shares the exact published/tenant boundary. */
  @Transactional(readOnly = true)
  public List<WorkflowStartOption> startableOptions(List<String> ids) {
    WorkflowAccess.requireAuthority(WorkflowResourceCodes.INSTANCES_START);
    final String tenant = WorkflowAccess.tenantId();
    WorkflowAccess.userId();
    if (ids == null || ids.isEmpty()) {
      return List.of();
    }
    if (ids.size() > 50
        || ids.stream().anyMatch(id -> id == null || id.isBlank() || id.length() > 36)) {
      throw new InvalidQueryException("流程选项查询范围超限");
    }
    return em
        .createQuery(
            "select d from WorkflowStartableReadModel d where d.tenantId = :tenant"
                + " and d.id in :ids order by d.name, d.id",
            WorkflowStartableReadModel.class)
        .setParameter("tenant", tenant)
        .setParameter("ids", ids)
        .setMaxResults(50)
        .getResultList()
        .stream()
        .map(WorkflowMatterQueries::startOption)
        .toList();
  }

  private static WorkflowStartOption startOption(WorkflowStartableReadModel definition) {
    return new WorkflowStartOption(
        definition.getId(),
        definition.getName(),
        definition.getCategory(),
        definition.getDescription(),
        definition.getLatestVersion());
  }

  private void requireView(String view) {
    switch (view) {
      case "started", "copied" -> {
        if (!WorkflowAccess.canViewPersonalMatters()) {
          WorkflowAccess.requireAuthority(WorkflowResourceCodes.INSTANCES_STARTED_VIEW);
        }
      }
      case "all" -> WorkflowAccess.requireAuthority(WorkflowResourceCodes.INSTANCES_VIEW);
      default -> throw new InvalidQueryException("不支持的事项分组");
    }
  }

  /** Queries started, copied or administrative matters with independent visibility predicates. */
  public PageResult<WorkflowMatter> query(String view, Map<String, String> filters, Pageable page) {
    return query(view, false, filters, page);
  }

  /** Applies the private archive to personal lists while preserving the manager view. */
  public PageResult<WorkflowMatter> query(
      String view, boolean archived, Map<String, String> filters, Pageable page) {
    requireView(view);
    if (archived && "all".equals(view)) {
      throw new InvalidQueryException("不支持的事项分组");
    }
    String tenant = WorkflowAccess.tenantId();
    String user = WorkflowAccess.userId();
    return labels.read(
        tenant,
        () ->
            WorkflowReadPages.query(
                em,
                WorkflowMatterReadModel.class,
                WorkflowMatter.class,
                filters,
                page,
                "startedAt",
                Set.of("title", "definitionName", "businessKey", "starterName"),
                (cb, query, root) -> {
                  var scope = boundary(cb, query, root, tenant, user, view);
                  return "all".equals(view)
                      ? scope
                      : cb.and(
                          scope,
                          WorkflowPersonalArchive.visible(
                              cb, query, root.get("id"), tenant, user, view, archived));
                },
                row -> WorkflowMatterProjection.item(row, row.getStarterName())));
  }

  /** Moves the caller's own started/copied matter entries into or out of the archive. */
  @Transactional
  public void archive(String view, List<String> ids, boolean archived) {
    if ("all".equals(view)) {
      throw new InvalidQueryException("不支持的事项分组");
    }
    requireView(view);
    String tenant = WorkflowAccess.tenantId();
    String user = WorkflowAccess.userId();
    WorkflowPersonalArchive.change(
        em,
        WorkflowMatterReadModel.class,
        "id",
        tenant,
        user,
        view,
        ids,
        archived,
        (cb, query, root) -> boundary(cb, query, root, tenant, user, view));
  }

  private Predicate boundary(
      CriteriaBuilder cb,
      CommonAbstractCriteria query,
      Root<WorkflowMatterReadModel> root,
      String tenant,
      String user,
      String view) {
    var scope = cb.equal(root.get("tenantId"), tenant);
    if ("started".equals(view)) {
      return cb.and(scope, cb.equal(root.get("starterId"), user));
    }
    if ("copied".equals(view)) {
      var watcher = query.subquery(Integer.class);
      var link = watcher.from(WorkflowInstanceWatcherEntity.class);
      watcher
          .select(cb.literal(1))
          .where(
              cb.equal(link.get("processInstanceId"), root.get("id")),
              cb.equal(link.get("tenantId"), tenant),
              cb.equal(link.get("userId"), user));
      return cb.and(scope, cb.exists(watcher));
    }
    return scope;
  }

  /** Returns the selected view's authorized query fields. */
  public Map<String, Object> schema(String view) {
    requireView(view);
    WorkflowAccess.tenantId();
    WorkflowAccess.userId();
    return WorkflowReadPages.schema(
        WorkflowMatter.class,
        "workflow.matter",
        Map.of("status", List.of("RUNNING", "COMPLETED", "REJECTED", "WITHDRAWN", "CANCELED")));
  }
}
