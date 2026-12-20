package org.simplepoint.plugin.content.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.Setter;

/** Immutable published snapshot of each version in a policy series for audit & diff inspection. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_content_policy_revisions",
    indexes = {
      @Index(name = "idx_content_pol_rev_series", columnList = "policy_series_id, version_number")
    })
public class ContentPolicyRevisionEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "policy_series_id", length = 64, nullable = false)
  private String policySeriesId;

  @Column(name = "policy_id", length = 64, nullable = false)
  private String policyId;

  @Column(name = "document_number", length = 80, nullable = false)
  private String documentNumber;

  @Column(name = "version_number", nullable = false)
  private int versionNumber;

  @Column(name = "version_label", length = 32, nullable = false)
  private String versionLabel;

  @Column(name = "title", length = 240, nullable = false)
  private String title;

  @Column(name = "summary", length = 500)
  private String summary;

  @Column(name = "content_markdown", columnDefinition = "text", nullable = false)
  private String contentMarkdown;

  @Column(name = "change_notes", length = 1000)
  private String changeNotes;

  @Column(name = "effective_date")
  private LocalDate effectiveDate;

  @Column(name = "status", length = 24, nullable = false)
  private String status;

  @Column(name = "published_by", length = 128)
  private String publishedBy;

  @Column(name = "published_by_name", length = 160)
  private String publishedByName;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;
}
