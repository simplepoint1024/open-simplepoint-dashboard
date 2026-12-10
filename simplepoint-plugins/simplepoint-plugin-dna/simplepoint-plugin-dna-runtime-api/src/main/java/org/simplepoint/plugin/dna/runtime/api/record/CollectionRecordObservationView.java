package org.simplepoint.plugin.dna.runtime.api.record;

import java.util.List;

/** Current endpoint revisions and edge observations; retained edges keep their last revision. */
public record CollectionRecordObservationView(long sourceVersion, List<Edge> edges) {
  /** Copies the observed edge list defensively. */
  public CollectionRecordObservationView {
    edges = List.copyOf(edges);
  }

  /** Observed revision and link state for one target record edge. */
  public record Edge(String targetRecordId, long targetVersion, long edgeVersion, boolean linked) {}
}
