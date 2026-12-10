package org.simplepoint.plugin.app.form.api.model.relation;

import java.util.List;

/** Browser commands use logical page/record identities and observed revisions. */
public final class FormCollectionOperation {
  private FormCollectionOperation() {}

  /** Requested link or unlink selection of member record IDs. */
  public record Selection(String memberId, List<String> members, boolean link) {
    /** Normalizes the member list into an immutable copy. */
    public Selection {
      members = members == null ? List.of() : List.copyOf(members);
    }
  }

  /** Observed link state and optimistic versions for one collection edge. */
  public record Edge(String memberId, Long memberVersion, Long edgeVersion, boolean linked) {}

  /** Server snapshot of anchor version and current collection edge versions. */
  public record Observation(long anchorVersion, List<Edge> edges) {
    /** Copies observed edges into an immutable list. */
    public Observation {
      edges = List.copyOf(edges);
    }
  }

  /** Idempotent command to link or unlink collection edges against observed versions. */
  public record Command(Long anchorVersion, List<Edge> edges, boolean link, String idempotencyKey) {
    /** Normalizes edges into an immutable list. */
    public Command {
      edges = edges == null ? List.of() : List.copyOf(edges);
    }
  }
}
