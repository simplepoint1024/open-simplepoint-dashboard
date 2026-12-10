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
  /** Composite primary key identifying a tenant, form, and draft revision freeze receipt. */
  @Embeddable
  public record Key(
      @Column(name = "tenant_id", length = 64) String tenantId,
      @Column(name = "form_id", length = 36) String formId,
      @Column(name = "draft_revision") long revision)
      implements Serializable {}

  @EmbeddedId private Key id;

  @Column(name = "version_number", nullable = false, updatable = false)
  private int versionNumber;

  /** Required default constructor for JPA. */
  protected FormFreezeReceipt() {}

  /** Creates a freeze receipt linking a draft revision key to its frozen version number. */
  public FormFreezeReceipt(Key id, int versionNumber) {
    this.id = id;
    this.versionNumber = versionNumber;
  }
}
