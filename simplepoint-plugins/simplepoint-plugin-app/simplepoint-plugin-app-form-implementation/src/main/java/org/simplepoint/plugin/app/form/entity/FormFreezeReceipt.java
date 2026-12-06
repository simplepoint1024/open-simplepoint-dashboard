package org.simplepoint.plugin.app.form.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;

/** Records which immutable version a successful freeze returned for a specific draft revision. */
@Entity
@Table(name = "simpoint_app_form_freezes")
public class FormFreezeReceipt {
  @Embeddable
  public record Key(
      @Column(name = "tenant_id", length = 64) String tenantId,
      @Column(name = "form_id", length = 36) String formId,
      @Column(name = "draft_revision") long revision) implements Serializable {}

  @EmbeddedId private Key id;

  @Column(name = "version_number", nullable = false, updatable = false)
  private int versionNumber;

  protected FormFreezeReceipt() {}

  public FormFreezeReceipt(Key id, int versionNumber) {
    this.id = id;
    this.versionNumber = versionNumber;
  }
}
