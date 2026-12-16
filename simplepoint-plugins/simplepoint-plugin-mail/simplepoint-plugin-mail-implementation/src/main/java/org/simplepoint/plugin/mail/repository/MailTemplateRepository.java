package org.simplepoint.plugin.mail.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.mail.api.entity.MailTemplateEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for scope-owned reusable mail templates. */
@Repository
public interface MailTemplateRepository extends JpaRepository<MailTemplateEntity, String> {

  /** Lists all non-deleted templates across all scopes. */
  @Query("""
      select t from MailTemplateEntity t
      where t.deletedAt is null
      order by t.builtIn desc, t.createdAt desc, t.id desc
      """)
  List<MailTemplateEntity> findActiveAll();

  /** Finds a non-deleted template by id. */
  @Query("""
      select t from MailTemplateEntity t
      where t.id = :id
        and t.deletedAt is null
      """)
  Optional<MailTemplateEntity> findActiveById(@Param("id") String id);

  /** Lists non-deleted global templates (null tenantId) for the given scope. */
  @Query("""
      select t from MailTemplateEntity t
      where t.scopeType = :scopeType
        and t.tenantId is null
        and t.deletedAt is null
      order by t.builtIn desc, t.createdAt desc, t.id desc
      """)
  List<MailTemplateEntity> findActiveGlobalByScope(@Param("scopeType") String scopeType);

  /** Lists non-deleted templates owned by a specific scope and tenant. */
  @Query("""
      select t from MailTemplateEntity t
      where t.scopeType = :scopeType
        and t.tenantId = :tenantId
        and t.deletedAt is null
      order by t.builtIn desc, t.createdAt desc, t.id desc
      """)
  List<MailTemplateEntity> findActiveByScopeAndTenant(
      @Param("scopeType") String scopeType, @Param("tenantId") String tenantId);

  /** Finds a non-deleted global template by scope and case-insensitive code. */
  @Query("""
      select t from MailTemplateEntity t
      where t.scopeType = :scopeType
        and t.tenantId is null
        and lower(t.code) = lower(:code)
        and t.deletedAt is null
      """)
  Optional<MailTemplateEntity> findActiveGlobalByScopeAndCode(
      @Param("scopeType") String scopeType, @Param("code") String code);

  /** Finds a non-deleted tenant-scoped template by scope, tenant, and case-insensitive code. */
  @Query("""
      select t from MailTemplateEntity t
      where t.scopeType = :scopeType
        and t.tenantId = :tenantId
        and lower(t.code) = lower(:code)
        and t.deletedAt is null
      """)
  Optional<MailTemplateEntity> findActiveByScopeTenantAndCode(
      @Param("scopeType") String scopeType,
      @Param("tenantId") String tenantId,
      @Param("code") String code);
}
