package org.simplepoint.plugin.app.form.api.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Public rights and selection for one registered service and published form page. */
public final class FormEventSubscription {
  private FormEventSubscription() {}

  /** Lifecycle event types that can be subscribed to on a form page. */
  public enum Kind {
    SUBMITTED,
    APPROVED,
    REJECTED,
    WITHDRAWN
  }

  /** Delivery payload mode for subscribed form events. */
  public enum Mode {
    REFERENCE,
    INLINE
  }

  /** Subscribed event kinds, selected fields, detail fields, and delivery mode. */
  public record Selection(
      Set<Kind> events, Set<String> fields, Map<String, Set<String>> details, Mode mode) {
    /** Normalizes and validates the event and field selection bounds. */
    public Selection {
      events = events == null ? Set.of() : Set.copyOf(events);
      fields = fields == null ? Set.of() : Set.copyOf(fields);
      var normalized = new java.util.TreeMap<String, Set<String>>();
      if (details != null) {
        details.forEach((detail, selected) -> normalized.put(detail, Set.copyOf(selected)));
      }
      details = Map.copyOf(normalized);
      if (mode == null
          || events.isEmpty()
          || fields.isEmpty() && details.isEmpty()
          || fields.size() + details.values().stream().mapToInt(Set::size).sum() > 32
          || details.size() > 8
          || details.values().stream().anyMatch(Set::isEmpty)) {
        throw new IllegalArgumentException("Invalid form event selection");
      }
      fields.forEach(FormEventSubscription::identifier);
      details.forEach(
          (detail, selected) -> {
            identifier(detail);
            selected.forEach(FormEventSubscription::identifier);
          });
    }

    /** Returns whether this selection covers all events, fields, details, and mode requested. */
    public boolean includes(Selection requested) {
      return events.containsAll(requested.events)
          && fields.containsAll(requested.fields)
          && requested.details.entrySet().stream()
              .allMatch(
                  entry ->
                      details.getOrDefault(entry.getKey(), Set.of()).containsAll(entry.getValue()))
          && (mode == Mode.INLINE || requested.mode == Mode.REFERENCE);
    }
  }

  /** Inbound action an external service is permitted to invoke on a form page. */
  public enum Action {
    CREATE_DRAFT,
    SUBMIT
  }

  /** External field alias mapping for one form detail table. */
  public record DetailInput(String detailId, Map<String, String> fields) {
    /** Validates the detail identifier and normalizes field alias mappings. */
    public DetailInput {
      identifier(detailId);
      fields = mappings(fields);
    }
  }

  /** External field aliases resolve to stable, service-authorized form field identities. */
  public record Invocation(
      Action action,
      Map<String, String> fields,
      Map<String, DetailInput> details,
      String definitionId,
      Integer definitionVersion) {
    /** Validates the invocation action, workflow binding, and field alias mappings. */
    public Invocation {
      if (action == null
          || (action == Action.SUBMIT) != (definitionId != null)
          || (action == Action.SUBMIT) != (definitionVersion != null)
          || definitionVersion != null && definitionVersion < 1) {
        throw new IllegalArgumentException("Invalid external invocation action");
      }
      if (definitionId != null) {
        identifier(definitionId);
      }
      fields = mappings(fields);
      details = details == null ? Map.of() : Map.copyOf(details);
      details.keySet().forEach(FormEventSubscription::identifier);
      if (details.size() > 8
          || details.values().stream().map(DetailInput::detailId).distinct().count()
              != details.size()
          || !java.util.Collections.disjoint(fields.keySet(), details.keySet())
          || fields.size()
                  + details.values().stream().mapToInt(detail -> detail.fields().size()).sum()
              > 32
          || fields.isEmpty() && details.isEmpty()
          || details.values().stream().anyMatch(detail -> detail.fields().isEmpty())) {
        throw new IllegalArgumentException("Invalid external input mappings");
      }
    }
  }

  /** Inbound capabilities granted to an external service for a form page. */
  public record Inbound(Invocation invocation, boolean acceptsResults) {
    /** Ensures at least one inbound capability is enabled. */
    public Inbound {
      if (invocation == null && !acceptsResults) {
        throw new IllegalArgumentException("An inbound action is required");
      }
    }
  }

  /** Command to create or update a service grant on a published form page. */
  public record Grant(
      String clientId,
      long expectedRevision,
      ApplicationFormRuntimeIdentity runtime,
      Selection allowed,
      FormCondition recordScope,
      Inbound inbound) {}

  /** Command for a subscribed service to update its selected subset of granted events. */
  public record Change(long expectedRevision, Selection selection) {}

  /** Current view of a service subscription grant and its active selection. */
  public record View(
      String id,
      String clientId,
      String applicationId,
      String pageId,
      int formVersion,
      long revision,
      Selection allowed,
      Selection selected,
      Instant changedAt,
      Inbound inbound) {}

  /** List of active subscription views visible to a client. */
  public record Catalog(List<View> subscriptions) {}

  /** Management summary for one external service integration on a form page. */
  public record Management(
      String clientId,
      View grant,
      FormCondition recordScope,
      long queued,
      long confirmed,
      long suppressed,
      Instant lastConfirmation,
      boolean supportsInbound) {}

  /** Counters summarizing inbound invocation processing for a client. */
  public record InvocationProgress(
      long pending, long accepted, long rejected, long attention, Instant lastReceived) {}

  /** Historical subscription grant record from an earlier form version or revision. */
  public record HistoricalGrant(
      String id,
      String clientId,
      String formId,
      int formVersion,
      long revision,
      Instant changedAt) {}

  /** Page of historical subscription grant records. */
  public record HistoryPage(List<HistoricalGrant> content, long totalElements) {}

  /** Management view containing runtime metadata, field catalog, and service grants. */
  public record ManagementPage(
      ApplicationFormRuntimeIdentity runtime,
      FormExecutionRule.FieldCatalog fields,
      List<Management> services,
      Map<String, InvocationProgress> inbound) {}

  private static Map<String, String> mappings(Map<String, String> fields) {
    var mappings = fields == null ? Map.<String, String>of() : Map.copyOf(fields);
    mappings.forEach(
        (alias, destination) -> {
          identifier(alias);
          identifier(destination);
        });
    if (mappings.size() > 32 || mappings.values().stream().distinct().count() != mappings.size()) {
      throw new IllegalArgumentException("Invalid external field mapping");
    }
    return mappings;
  }

  private static void identifier(String id) {
    if (id == null || !id.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}")) {
      throw new IllegalArgumentException("Invalid form event field identity");
    }
  }
}
