package org.simplepoint.plugin.rbac.core.base.repository;

import org.simplepoint.plugin.rbac.core.api.repository.PlatformIdentityRepository;
import org.simplepoint.security.entity.PlatformIdentity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository implementation for {@link PlatformIdentity} entities. */
public interface JpaPlatformIdentityRepository
    extends JpaRepository<PlatformIdentity, String>, PlatformIdentityRepository {}
