package org.simplepoint.plugin.rbac.core.base.repository;

import org.simplepoint.plugin.rbac.core.api.repository.SystemIdentityRepository;
import org.simplepoint.security.entity.SystemIdentity;
import org.springframework.data.jpa.repository.JpaRepository;

/** JPA repository implementation for {@link SystemIdentity} entities. */
public interface JpaSystemIdentityRepository
    extends JpaRepository<SystemIdentity, String>, SystemIdentityRepository {}
