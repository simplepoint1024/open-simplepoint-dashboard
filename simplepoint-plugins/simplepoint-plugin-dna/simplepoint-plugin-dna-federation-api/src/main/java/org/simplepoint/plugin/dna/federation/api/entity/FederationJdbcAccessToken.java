package org.simplepoint.plugin.dna.federation.api.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.simplepoint.core.base.entity.impl.BaseEntityImpl;

/**
 * Personal access token authorizing external DNA JDBC driver connections without storing or
 * transmitting the user's primary password.
 */
@Data
@Entity
@Table(name = "simpoint_dna_federation_jdbc_tokens")
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
public class FederationJdbcAccessToken extends BaseEntityImpl<String> {

  @Column(name = "user_id", length = 64, nullable = false)
  private String userId;

  @Column(name = "user_display_name", length = 128)
  private String userDisplayName;

  @Column(name = "token_name", length = 128, nullable = false)
  private String tokenName;

  @Column(name = "token_prefix", length = 32, nullable = false)
  private String tokenPrefix;

  @JsonIgnore
  @Column(name = "token_hash", length = 128, nullable = false, unique = true)
  private String tokenHash;

  @Column(name = "catalog_code", length = 128)
  private String catalogCode;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "read_only")
  private Boolean readOnly;

  @Column(name = "enabled")
  private Boolean enabled;

  @Column(name = "expires_at")
  private Instant expiresAt;

  @Column(name = "last_used_at")
  private Instant lastUsedAt;
}
