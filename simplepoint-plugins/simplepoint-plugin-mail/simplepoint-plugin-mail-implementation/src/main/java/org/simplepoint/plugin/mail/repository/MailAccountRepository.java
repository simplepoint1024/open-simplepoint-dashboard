package org.simplepoint.plugin.mail.repository;

import java.util.List;
import java.util.Optional;
import org.simplepoint.plugin.mail.api.entity.MailAccountEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for outbound SMTP mail accounts. */
@Repository
public interface MailAccountRepository extends JpaRepository<MailAccountEntity, String> {

  /** Lists all non-deleted mail accounts ordered with default first, then creation time ascending. */
  @Query("""
      select a from MailAccountEntity a
      where a.deletedAt is null
      order by a.defaultAccount desc, a.createdAt asc, a.id asc
      """)
  List<MailAccountEntity> findActiveAll();

  /** Lists all non-deleted enabled mail accounts ordered with default first, then creation time. */
  @Query("""
      select a from MailAccountEntity a
      where a.deletedAt is null
        and a.enabled = true
      order by a.defaultAccount desc, a.createdAt asc, a.id asc
      """)
  List<MailAccountEntity> findActiveEnabled();

  /** Finds a non-deleted mail account by primary id. */
  @Query("""
      select a from MailAccountEntity a
      where a.id = :id
        and a.deletedAt is null
      """)
  Optional<MailAccountEntity> findActiveById(@Param("id") String id);

  /** Finds a non-deleted mail account by case-insensitive code. */
  @Query("""
      select a from MailAccountEntity a
      where lower(a.code) = lower(:code)
        and a.deletedAt is null
      """)
  Optional<MailAccountEntity> findActiveByCode(@Param("code") String code);

  /** Finds all non-deleted enabled accounts marked as default. */
  @Query("""
      select a from MailAccountEntity a
      where a.defaultAccount = true
        and a.enabled = true
        and a.deletedAt is null
      order by a.createdAt asc, a.id asc
      """)
  List<MailAccountEntity> findActiveEnabledDefaults();

  /** Finds all non-deleted accounts currently marked as default regardless of enabled flag. */
  @Query("""
      select a from MailAccountEntity a
      where a.defaultAccount = true
        and a.deletedAt is null
      """)
  List<MailAccountEntity> findActiveAnyDefaults();

  /** Counts non-deleted enabled mail accounts. */
  @Query("""
      select count(a) from MailAccountEntity a
      where a.enabled = true
        and a.deletedAt is null
      """)
  long countActiveEnabled();
}
