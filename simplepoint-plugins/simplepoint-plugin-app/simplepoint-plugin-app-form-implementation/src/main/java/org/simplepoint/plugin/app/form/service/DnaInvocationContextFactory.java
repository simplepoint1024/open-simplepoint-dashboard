package org.simplepoint.plugin.app.form.service;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.simplepoint.calculation.WorkCalendarLookup;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.ResourceDataScope;
import org.simplepoint.core.ResourcePolicyContext;
import org.simplepoint.core.permission.PermissionExpression;
import org.simplepoint.core.query.QueryDocument;
import org.simplepoint.plugin.dna.runtime.api.context.DnaInvocationContext;
import org.simplepoint.plugin.dna.runtime.api.context.DnaResourcePolicy;

/** Captures the current platform authorization policy for one trusted APP-to-DNA call. */
public class DnaInvocationContextFactory {

  private static final String ORGANIZATION_ATTRIBUTE = "X-Org-Dept-Id";

  private final FormRequestContext requestContext;
  private final FormRelationTargetResolver relations;
  private final FormWorkCalendarResolver workCalendars;

  /** Creates the factory over the canonical form actor resolver. */
  public DnaInvocationContextFactory(
      final FormRequestContext requestContext, final FormRelationTargetResolver relations) {
    this(requestContext, relations, FormWorkCalendarResolver.noop());
  }

  /** Creates the factory over the canonical form actor and tenant work-calendar resolvers. */
  public DnaInvocationContextFactory(
      final FormRequestContext requestContext,
      final FormRelationTargetResolver relations,
      final FormWorkCalendarResolver workCalendars) {
    this.requestContext = requestContext;
    this.relations = java.util.Objects.requireNonNull(relations, "relations");
    this.workCalendars =
        workCalendars == null ? FormWorkCalendarResolver.noop() : workCalendars;
  }

  /** Resolves active tenant work calendars for writeback or execution-rule formula evaluation. */
  WorkCalendarLookup workCalendars(final String tenantId) {
    return workCalendars.lookup(tenantId);
  }

  /**
   * Captures current target policies for writes and accepted submission intents, never for plain
   * lists.
   */
  public DnaInvocationContext forWrite(
      final PublishedApplicationFormResolver.PublishedApplicationForm form) {
    return form.document().relations().isEmpty()
        ? forForm(form)
        : forRelations(form, relations.availableForWrite(form));
  }

  /** Returns an exact target context, or null when a delegated request omitted its own policy. */
  public DnaInvocationContext forRelatedRead(
      final PublishedApplicationFormResolver.PublishedApplicationForm source,
      final PublishedApplicationFormResolver.PublishedApplicationForm target) {
    var combined = forRelations(source, List.of(target));
    if (target.resourceCode().equals(combined.resourceCode())) {
      return combined;
    }
    var policy = combined.additionalResourcePolicies().get(target.resourceCode());
    if (policy == null) {
      return null;
    }
    return new DnaInvocationContext(
        combined.tenantId(),
        combined.actorId(),
        combined.organizationId(),
        target.resourceCode(),
        combined.administrator(),
        combined.resources(),
        policy.dataScopeType(),
        policy.departmentIds(),
        policy.dataScopeIncludeSelf(),
        policy.dataScopeExpressions(),
        policy.fieldPermissions(),
        Map.of(),
        combined.workCalendars());
  }

  /** Produces a bounded immutable snapshot; DNA revalidates its model and resource bindings. */
  public DnaInvocationContext current() {
    return snapshot(ResourcePolicyContext.get(), true, true);
  }

  /** Produces policy for a server-resolved dynamic APP page resource. */
  public DnaInvocationContext forResource(final String resourceCode) {
    if (resourceCode == null || resourceCode.isBlank() || resourceCode.length() > 200) {
      throw new IllegalArgumentException("resourceCode is required");
    }
    return snapshot(resourceCode.trim(), true, true);
  }

  /** Applies derived-field restrictions to the trusted policy used for queries and mutations. */
  public DnaInvocationContext forForm(
      final PublishedApplicationFormResolver.PublishedApplicationForm form) {
    var calculationDocument =
        form.calculationDocument() == null ? form.document() : form.calculationDocument();
    return forForm(form, FormCalculationCompiler.hasCalculations(calculationDocument));
  }

  private DnaInvocationContext forForm(
      final PublishedApplicationFormResolver.PublishedApplicationForm form,
      final boolean includeWorkCalendars) {
    var context = snapshot(form.resourceCode().trim(), true, includeWorkCalendars);
    var permissions = FormCalculationPermissions.restrict(form, context.fieldPermissions());
    if (permissions == context.fieldPermissions()) {
      return context;
    }
    return new DnaInvocationContext(
        context.tenantId(),
        context.actorId(),
        context.organizationId(),
        context.resourceCode(),
        context.administrator(),
        context.resources(),
        context.dataScopeType(),
        context.departmentIds(),
        context.dataScopeIncludeSelf(),
        context.dataScopeExpressions(),
        permissions,
        context.additionalResourcePolicies(),
        context.workCalendars());
  }

  /**
   * Tightens a target-form invocation context by strictly intersecting an additional row-level
   * {@link ResourceDataScope} (such as an independent analytics dashboard DataScope). Never weakens
   * the target form's DataScope or relaxes any target form FieldScope restrictions.
   */
  public DnaInvocationContext intersectScope(
      final DnaInvocationContext base, final @Nullable ResourceDataScope additionalScope) {
    if (base == null || additionalScope == null) {
      return base;
    }
    String additionalType =
        additionalScope.type() == null ? "DENY" : additionalScope.type().trim();
    if ("ALL".equals(additionalType)) {
      return base;
    }
    String baseType =
        base.dataScopeType() == null
            ? (base.administrator() ? "ALL" : "DENY")
            : base.dataScopeType().trim();
    if ("ALL".equals(baseType)) {
      return withRowScope(base, additionalScope);
    }

    Set<String> baseDepts = base.departmentIds() == null ? Set.of() : base.departmentIds();
    List<String> baseExprs =
        base.dataScopeExpressions() == null ? List.of() : base.dataScopeExpressions();
    boolean baseHasSelf = "SELF".equals(baseType) || base.dataScopeIncludeSelf();
    boolean baseHasDepts =
        Set.of("DEPT", "DEPT_AND_BELOW", "CUSTOM").contains(baseType) && !baseDepts.isEmpty();
    boolean baseEmpty = !baseHasSelf && !baseHasDepts && baseExprs.isEmpty();

    Set<String> additionalDepts =
        additionalScope.departmentIds() == null ? Set.of() : additionalScope.departmentIds();
    List<String> additionalExprs =
        additionalScope.expressions() == null ? List.of() : additionalScope.expressions();
    boolean additionalHasSelf = "SELF".equals(additionalType) || additionalScope.includeSelf();
    boolean additionalHasDepts =
        Set.of("DEPT", "DEPT_AND_BELOW", "CUSTOM").contains(additionalType)
            && !additionalDepts.isEmpty();
    boolean additionalEmpty =
        !additionalHasSelf && !additionalHasDepts && additionalExprs.isEmpty();

    if (baseEmpty || additionalEmpty) {
      return withRowScope(base, new ResourceDataScope("DENY", Set.of(), false, List.of()));
    }

    boolean hasCrossTerm =
        (baseHasSelf && !additionalHasSelf && additionalHasDepts)
            || (!baseHasSelf && additionalHasSelf && baseHasDepts);
    if (baseExprs.isEmpty() && additionalExprs.isEmpty() && !hasCrossTerm) {
      boolean bothSelf = baseHasSelf && additionalHasSelf;
      Set<String> commonDepts = new LinkedHashSet<>();
      if (baseHasDepts && additionalHasDepts) {
        for (String deptId : baseDepts) {
          if (additionalDepts.contains(deptId)) {
            commonDepts.add(deptId);
          }
        }
      }
      if (!commonDepts.isEmpty()) {
        return withRowScope(
            base, new ResourceDataScope("CUSTOM", Set.copyOf(commonDepts), bothSelf, List.of()));
      }
      if (bothSelf) {
        return withRowScope(base, new ResourceDataScope("SELF", Set.of(), false, List.of()));
      }
      return withRowScope(base, new ResourceDataScope("DENY", Set.of(), false, List.of()));
    }

    QueryDocument.Node nodeF =
        toScopePredicateNode(baseHasSelf, baseHasDepts ? baseDepts : Set.of(), baseExprs);
    QueryDocument.Node nodeD =
        toScopePredicateNode(
            additionalHasSelf,
            additionalHasDepts ? additionalDepts : Set.of(),
            additionalExprs);
    String combined =
        PermissionExpression.format(
            new QueryDocument.Node("and", null, null, List.of(nodeF, nodeD)));
    return withRowScope(base, new ResourceDataScope("DENY", Set.of(), false, List.of(combined)));
  }

  private static QueryDocument.Node toScopePredicateNode(
      final boolean includeSelf, final Set<String> deptIds, final List<String> expressions) {
    List<QueryDocument.Node> branches = new ArrayList<>();
    if (includeSelf) {
      branches.add(
          new QueryDocument.Node(
              "equals",
              "created_by",
              JsonNodeFactory.instance.objectNode().put("context", "user.id"),
              List.of()));
    }
    if (!deptIds.isEmpty()) {
      List<String> sorted = new ArrayList<>(new TreeSet<>(deptIds));
      if (sorted.size() == 1) {
        branches.add(
            new QueryDocument.Node(
                "equals",
                "created_org_dept_id",
                JsonNodeFactory.instance.textNode(sorted.getFirst()),
                List.of()));
      } else {
        var array = JsonNodeFactory.instance.arrayNode();
        sorted.forEach(array::add);
        branches.add(new QueryDocument.Node("in", "created_org_dept_id", array, List.of()));
      }
    }
    for (String expr : expressions) {
      if (expr != null && !expr.isBlank()) {
        branches.add(PermissionExpression.parse(expr));
      }
    }
    if (branches.size() == 1) {
      return branches.getFirst();
    }
    return new QueryDocument.Node("or", null, null, branches);
  }

  private static DnaInvocationContext withRowScope(
      final DnaInvocationContext base, final ResourceDataScope scope) {
    return new DnaInvocationContext(
        base.tenantId(),
        base.actorId(),
        base.organizationId(),
        base.resourceCode(),
        base.administrator(),
        base.resources(),
        scope.type(),
        scope.departmentIds(),
        scope.includeSelf(),
        scope.expressions(),
        base.fieldPermissions(),
        base.additionalResourcePolicies(),
        base.workCalendars(),
        base.organizationIds());
  }

  /** A delegated publication must supply the target's policy, never the initiating page's defaults. */
  DnaInvocationContext forCollectionMigrationRead(
      PublishedApplicationFormResolver.PublishedApplicationForm target) {
    var authorization = AuthorizationContextHolder.getContext();
    if (authorization == null
        || !authorization.isResourcePolicyDefaultsResolved()
            && (resourceScope(authorization, target.resourceCode()) == null
                || resourceFields(authorization, target.resourceCode()) == null)
            && !org.simplepoint.core.AuthorizationScopeGuards.isPlatformAdministrator(authorization)) {
      throw new org.simplepoint.plugin.app.form.api.error.ApplicationFormException(
          org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "The target page's record policy is unavailable");
    }
    return forForm(target);
  }

  /**
   * Captures only server-resolved relation participants. Missing target grants stay absent so an
   * unchanged retained reference need not disclose or reauthorize an inaccessible target.
   */
  public DnaInvocationContext forRelations(
      final PublishedApplicationFormResolver.PublishedApplicationForm source,
      final Collection<PublishedApplicationFormResolver.PublishedApplicationForm> targets) {
    if (targets == null || targets.size() > 50) {
      throw new IllegalArgumentException("Related form budget exceeded");
    }
    var actor = requestContext.requireActor();
    if (!actor.tenantId().equals(source.tenantId())) {
      throw new IllegalArgumentException("Related forms must share the active tenant");
    }
    var primary = forForm(source);
    var authorization = AuthorizationContextHolder.getContext();
    Collection<String> allAuthorized =
        authorization == null || authorization.getResources() == null
            ? Set.of()
            : authorization.getResources();
    Map<String, String> primaryFields = primary.fieldPermissions();
    Map<String, DnaResourcePolicy> policies = new TreeMap<>();
    java.util.LinkedHashSet<String> relevantResourcePrefixes = new java.util.LinkedHashSet<>();
    relevantResourcePrefixes.add(source.resourceCode());
    Map<String, PublishedApplicationFormResolver.PublishedApplicationForm> identities =
        new HashMap<>();
    identities.put(source.resourceCode(), source);
    for (var target : targets) {
      if (!actor.tenantId().equals(target.tenantId())) {
        throw new IllegalArgumentException("Related forms must share the active tenant");
      }
      var prior = identities.putIfAbsent(target.resourceCode(), target);
      if (prior != null) {
        if (!prior.applicationId().equals(target.applicationId())
            || !prior.formId().equals(target.formId())
            || !prior.physicalModelId().equals(target.physicalModelId())) {
          throw new IllegalArgumentException("Related resource has conflicting form identities");
        }
      }
      if (!primary.administrator() && !allAuthorized.contains(target.resourceCode())) {
        continue;
      }
      if (!target.resourceCode().equals(primary.resourceCode())
          && !authorization.isResourcePolicyDefaultsResolved()
          && (resourceScope(authorization, target.resourceCode()) == null
              || resourceFields(authorization, target.resourceCode()) == null)) {
        // RPC/submission contexts may contain all grant names but only a subset of page policies.
        // Missing target policy cannot be reconstructed from the source page's top-level scope.
        continue;
      }
      relevantResourcePrefixes.add(target.resourceCode());
      var selected = forForm(target, false);
      if (target.resourceCode().equals(primary.resourceCode())) {
        primaryFields = restrictTogether(primaryFields, selected.fieldPermissions());
        continue;
      }
      var previous = policies.get(target.resourceCode());
      var targetFields =
          previous == null
              ? selected.fieldPermissions()
              : restrictTogether(previous.fieldPermissions(), selected.fieldPermissions());
      policies.put(
          target.resourceCode(),
          new DnaResourcePolicy(
              "1",
              selected.dataScopeType() == null
                  ? selected.administrator() ? "ALL" : "DENY"
                  : selected.dataScopeType(),
              selected.departmentIds(),
              selected.dataScopeIncludeSelf(),
              selected.dataScopeExpressions(),
              targetFields));
    }
    return new DnaInvocationContext(
        primary.tenantId(),
        primary.actorId(),
        primary.organizationId(),
        primary.resourceCode(),
        primary.administrator(),
        scopedResources(authorization, relevantResourcePrefixes),
        primary.dataScopeType() == null
            ? primary.administrator() ? "ALL" : "DENY"
            : primary.dataScopeType(),
        primary.departmentIds(),
        primary.dataScopeIncludeSelf(),
        primary.dataScopeExpressions(),
        primaryFields,
        policies,
        primary.workCalendars(),
        primary.organizationIds());
  }

  private static Map<String, String> restrictTogether(
      Map<String, String> left, Map<String, String> right) {
    var result = new HashMap<>(left);
    var order = List.of("HIDDEN", "MASKED", "VISIBLE", "EDITABLE");
    right.forEach(
        (field, access) ->
            result.merge(
                field,
                access,
                (first, second) -> {
                  int a = order.indexOf(first);
                  int b = order.indexOf(second);
                  if (a < 0 || b < 0) {
                    throw new IllegalArgumentException("Invalid related field access");
                  }
                  return a <= b ? first : second;
                }));
    return Map.copyOf(result);
  }

  /**
   * Produces a tenant-scoped server-only invariant context (never exposed to browser responses or
   * mutations) for cross-record uniqueness/overlap and cross-form quota validation.
   */
  DnaInvocationContext forTenantInvariantCheck(final String resourceCode) {
    if (resourceCode == null || resourceCode.isBlank() || resourceCode.length() > 200) {
      throw new IllegalArgumentException("resourceCode is required");
    }
    FormRequestContext.FormActor actor = requestContext.requireActor();
    AuthorizationContext authorization = AuthorizationContextHolder.getContext();
    return new DnaInvocationContext(
        actor.tenantId(),
        actor.actorId(),
        authorization == null ? null : authorization.getAttribute(ORGANIZATION_ATTRIBUTE),
        resourceCode.trim(),
        true,
        scopedResources(authorization, List.of(resourceCode.trim())),
        "ALL",
        Set.of(),
        true,
        List.of(),
        Map.of(),
        Map.of(),
        List.of());
  }

  /**
   * Produces the same page and row scope while allowing server-only invariant validation to read
   * the complete record. The returned context must never be used to render a response or mutate.
   */
  DnaInvocationContext forResourceValidation(final String resourceCode) {
    if (resourceCode == null || resourceCode.isBlank() || resourceCode.length() > 200) {
      throw new IllegalArgumentException("resourceCode is required");
    }
    return snapshot(resourceCode.trim(), false, false);
  }

  private DnaInvocationContext snapshot(
      final String resourceCode,
      final boolean includeFieldPermissions,
      final boolean includeWorkCalendars) {
    FormRequestContext.FormActor actor = requestContext.requireActor();
    AuthorizationContext authorization = AuthorizationContextHolder.getContext();
    ResourceDataScope scope = resourceScope(authorization, resourceCode);
    Map<String, String> fieldPermissions = resourceFields(authorization, resourceCode);
    return new DnaInvocationContext(
        actor.tenantId(),
        actor.actorId(),
        authorization == null ? null : authorization.getAttribute(ORGANIZATION_ATTRIBUTE),
        resourceCode,
        org.simplepoint.core.AuthorizationScopeGuards.isPlatformAdministrator(authorization),
        scopedResources(
            authorization, resourceCode == null ? List.of() : List.of(resourceCode)),
        scope == null ? dataScopeType(authorization) : scope.type(),
        scope == null ? departmentIds(authorization) : scope.departmentIds(),
        scope == null ? includeSelf(authorization) : scope.includeSelf(),
        scope == null ? List.of() : scope.expressions(),
        includeFieldPermissions && fieldPermissions != null ? fieldPermissions : Map.of(),
        Map.of(),
        includeWorkCalendars ? workCalendars.dnaSnapshots(actor.tenantId()) : List.of(),
        organizationSubtreeIds(authorization));
  }

  private static Set<String> organizationSubtreeIds(final AuthorizationContext context) {
    if (context == null) {
      return Set.of();
    }
    String raw =
        context.getAttribute(
            org.simplepoint.core.permission.PermissionExpression.ORG_SUBTREE_IDS_ATTRIBUTE);
    if (raw == null || raw.isBlank()) {
      return Set.of();
    }
    java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
    for (String part : raw.split(",")) {
      String trimmed = part.trim();
      if (!trimmed.isEmpty()) {
        ids.add(trimmed);
      }
    }
    return ids.isEmpty() ? Set.of() : Set.copyOf(ids);
  }

  /**
   * Projects only the caller's grants relevant to the invoked form and its server-resolved targets
   * so large multi-module tenants never leak unrelated grants or exceed RPC context budgets.
   */
  private static Set<String> scopedResources(
      final AuthorizationContext authorization, final Collection<String> prefixes) {
    if (authorization == null
        || authorization.getResources() == null
        || authorization.getResources().isEmpty()) {
      return Set.of();
    }
    if (prefixes == null || prefixes.isEmpty()) {
      return Set.copyOf(authorization.getResources());
    }
    java.util.LinkedHashSet<String> filtered = new java.util.LinkedHashSet<>();
    for (String grant : authorization.getResources()) {
      if (grant == null || grant.isBlank()) {
        continue;
      }
      for (String prefix : prefixes) {
        if (prefix != null
            && !prefix.isBlank()
            && (grant.equals(prefix) || grant.startsWith(prefix + "."))) {
          filtered.add(grant);
          break;
        }
      }
    }
    return Set.copyOf(filtered);
  }

  private static ResourceDataScope resourceScope(
      final AuthorizationContext context, final String resourceCode) {
    if (context == null || resourceCode == null || context.getResourceDataScopes() == null) {
      return null;
    }
    return context.getResourceDataScopes().get(resourceCode);
  }

  static Map<String, String> resourceFields(
      final AuthorizationContext context, final String resourceCode) {
    if (context == null) {
      return null;
    }
    if (resourceCode != null && context.getResourceFieldPermissions() != null) {
      Map<String, String> scoped = context.getResourceFieldPermissions().get(resourceCode);
      if (scoped != null) {
        return scoped;
      }
    }
    return context.getFieldPermissions();
  }

  private static String dataScopeType(final AuthorizationContext context) {
    return context == null ? null : context.getDataScopeType();
  }

  private static Set<String> departmentIds(final AuthorizationContext context) {
    return context == null || context.getDeptIds() == null ? Set.of() : context.getDeptIds();
  }

  private static boolean includeSelf(final AuthorizationContext context) {
    return context != null && Boolean.TRUE.equals(context.getDataScopeIncludeSelf());
  }
}
