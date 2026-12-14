package org.simplepoint.plugin.rbac.tenant.service.impl;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;
import org.simplepoint.core.security.ServiceClientIdentity;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.MemberSnapshot;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.OrganizationNode;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.simplepoint.remoting.RemoteProvider;
import org.simplepoint.security.identity.UserDisplayName;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Identity-owned read-only directory adapter serving bounded organization and active member
 * snapshots to the contacts module without exposing entity CRUD or cross-module table coupling.
 */
@Service
@RemoteProvider
@Transactional(readOnly = true)
public class ContactsDirectoryImpl implements ContactsDirectory {

  private static final int MAX_ORGANIZATIONS = 2000;
  private static final int MAX_MEMBERS = 5000;

  private static final String EXPLICIT_NAME_SQL =
      "coalesce(nullif(trim(u.name), ''), "
          + "nullif(trim(concat(trim(concat(coalesce(trim(u.family_name), ''), ' ', "
          + "coalesce(trim(u.middle_name), ''))), ' ', coalesce(trim(u.given_name), ''))), ''))";

  private final JdbcTemplate jdbc;

  /** Uses the identity module's storage binding rather than a host primary data source. */
  public ContactsDirectoryImpl(final DataSource source) {
    this.jdbc = new JdbcTemplate(source);
  }

  @Override
  public Optional<TenantSummary> findTenant(final String tenantId) {
    requireServiceCaller();
    requireIdentifier(tenantId);
    List<TenantSummary> rows =
        jdbc.query(
            "select id, name, tenant_type, logo, owner_id from simpoint_saas_tenants"
                + " where id = ? and deleted_at is null",
            ContactsDirectoryImpl::mapTenant,
            tenantId.trim());
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  @Override
  public List<OrganizationNode> listEnabledOrganizations(final String tenantId) {
    requireServiceCaller();
    requireIdentifier(tenantId);
    String sql =
        "select o.id, o.name, o.code, o.parent_id, o.organization_type, o.description,"
            + " o.sort, o.leader_id,"
            + " (select count(distinct m.user_id) from simpoint_saas_tenant_user_rel m"
            + "  join simpoint_ac_users u on u.id = m.user_id"
            + "  where m.tenant_id = o.tenant_id and m.org_id = o.id"
            + "    and m.deleted_at is null and coalesce(m.enabled, true) = true"
            + "    and u.deleted_at is null and coalesce(u.enabled, true) = true)"
            + " as direct_member_count"
            + " from simpoint_saas_organizations o"
            + " where o.tenant_id = ? and o.deleted_at is null and o.enabled = true"
            + " order by coalesce(o.sort, 2147483647) asc, o.name asc, o.id asc"
            + " limit ?";
    return jdbc.query(sql, ContactsDirectoryImpl::mapOrg, tenantId.trim(), MAX_ORGANIZATIONS);
  }

  @Override
  public List<MemberSnapshot> listActiveMembers(final String tenantId) {
    requireServiceCaller();
    requireIdentifier(tenantId);
    String sql =
        "select u.id, "
            + EXPLICIT_NAME_SQL
            + " as explicit_name, u.nickname, u.picture, u.email, u.phone_number,"
            + " o.id as org_id, o.name as org_name,"
            + " coalesce(m.user_type, 'INTERNAL') as user_type"
            + " from simpoint_saas_tenants t"
            + " join simpoint_ac_users u on u.deleted_at is null"
            + "   and coalesce(u.enabled, true) = true"
            + " left join simpoint_saas_tenant_user_rel m"
            + "   on m.tenant_id = t.id and m.user_id = u.id and m.deleted_at is null"
            + " left join simpoint_saas_organizations o"
            + "   on o.id = m.org_id and o.tenant_id = t.id"
            + "   and o.deleted_at is null and o.enabled = true"
            + " where t.id = ? and t.deleted_at is null"
            + "   and (t.owner_id = u.id or (m.user_id is not null"
            + "        and coalesce(m.enabled, true) = true))"
            + " order by "
            + UserDisplayName.SQL
            + " asc, u.id asc"
            + " limit ?";
    return jdbc.query(sql, ContactsDirectoryImpl::mapMember, tenantId.trim(), MAX_MEMBERS);
  }

  @Override
  public Optional<MemberSnapshot> findActiveMember(final String tenantId, final String userId) {
    requireServiceCaller();
    requireIdentifier(tenantId);
    requireIdentifier(userId);
    String sql =
        "select u.id, "
            + EXPLICIT_NAME_SQL
            + " as explicit_name, u.nickname, u.picture, u.email, u.phone_number,"
            + " o.id as org_id, o.name as org_name,"
            + " coalesce(m.user_type, 'INTERNAL') as user_type"
            + " from simpoint_saas_tenants t"
            + " join simpoint_ac_users u on u.id = ? and u.deleted_at is null"
            + "   and coalesce(u.enabled, true) = true"
            + " left join simpoint_saas_tenant_user_rel m"
            + "   on m.tenant_id = t.id and m.user_id = u.id and m.deleted_at is null"
            + " left join simpoint_saas_organizations o"
            + "   on o.id = m.org_id and o.tenant_id = t.id"
            + "   and o.deleted_at is null and o.enabled = true"
            + " where t.id = ? and t.deleted_at is null"
            + "   and (t.owner_id = u.id or (m.user_id is not null"
            + "        and coalesce(m.enabled, true) = true))"
            + " limit 1";
    List<MemberSnapshot> rows =
        jdbc.query(sql, ContactsDirectoryImpl::mapMember, userId.trim(), tenantId.trim());
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  private static TenantSummary mapTenant(final ResultSet rs, final int rowNum)
      throws SQLException {
    return new TenantSummary(
        rs.getString("id"),
        rs.getString("name"),
        rs.getString("tenant_type"),
        rs.getString("logo"),
        rs.getString("owner_id"));
  }

  private static OrganizationNode mapOrg(final ResultSet rs, final int rowNum)
      throws SQLException {
    Object sortObj = rs.getObject("sort");
    Integer sort = sortObj == null ? null : ((Number) sortObj).intValue();
    return new OrganizationNode(
        rs.getString("id"),
        rs.getString("name"),
        rs.getString("code"),
        UserDisplayName.text(rs.getString("parent_id")),
        UserDisplayName.text(rs.getString("organization_type")),
        UserDisplayName.text(rs.getString("description")),
        sort,
        UserDisplayName.text(rs.getString("leader_id")),
        rs.getLong("direct_member_count"));
  }

  private static MemberSnapshot mapMember(final ResultSet rs, final int rowNum)
      throws SQLException {
    return new MemberSnapshot(
        rs.getString("id"),
        UserDisplayName.text(rs.getString("explicit_name")),
        UserDisplayName.text(rs.getString("nickname")),
        UserDisplayName.text(rs.getString("picture")),
        UserDisplayName.text(rs.getString("email")),
        UserDisplayName.text(rs.getString("phone_number")),
        UserDisplayName.text(rs.getString("org_id")),
        UserDisplayName.text(rs.getString("org_name")),
        UserDisplayName.text(rs.getString("user_type")));
  }

  private static void requireServiceCaller() {
    if (ServiceClientIdentity.authenticatedClientId(
            SecurityContextHolder.getContext().getAuthentication())
        .isEmpty()) {
      throw new AccessDeniedException(
          "Contacts directory requires an authenticated service client");
    }
  }

  private static void requireIdentifier(final String value) {
    if (value == null || value.isBlank() || value.codePointCount(0, value.length()) > 64) {
      throw new IllegalArgumentException("Invalid contacts directory identifier");
    }
  }
}
