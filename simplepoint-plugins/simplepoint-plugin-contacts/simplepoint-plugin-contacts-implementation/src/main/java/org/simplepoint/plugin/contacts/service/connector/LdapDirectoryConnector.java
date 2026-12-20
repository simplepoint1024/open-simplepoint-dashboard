package org.simplepoint.plugin.contacts.service.connector;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.naming.Context;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import javax.naming.directory.SearchControls;
import javax.naming.directory.SearchResult;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectionTestResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorRuntimeConfig;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorType;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryDepartmentRecord;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryFetchResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryUserRecord;
import org.simplepoint.plugin.contacts.api.ExternalDirectoryConnector;
import org.simplepoint.plugin.contacts.service.DirectoryEndpointSafetyValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * LDAP / Active Directory connector backed by standard JDK JNDI {@link InitialDirContext} with
 * connect/read timeouts, strict {@code ldap://}/{@code ldaps://} URL validation, and safe filter
 * validation/escaping.
 */
@Component
public class LdapDirectoryConnector implements ExternalDirectoryConnector {

  public static final String DEFAULT_DEPT_FILTER =
      "(|(objectClass=organizationalUnit)(objectClass=organization))";
  public static final String DEFAULT_USER_FILTER =
      "(|(objectClass=inetOrgPerson)(objectClass=person)(objectClass=user))";
  private static final String LDAP_CONTEXT_FACTORY = "com.sun.jndi.ldap.LdapCtxFactory";
  private static final String CONNECT_TIMEOUT_MS = "5000";
  private static final String READ_TIMEOUT_MS = "10000";
  private static final int SEARCH_TIME_LIMIT_MS = 10_000;
  private static final long MAX_DEPT_RESULTS = 500L;
  private static final long MAX_USER_RESULTS = 2_000L;
  private static final long SAMPLE_LIMIT = 20L;

  private final DirectoryEndpointSafetyValidator endpointValidator;
  private final DirContextFactory contextFactory;

  /** Creates the LDAP/AD connector backed by standard JNDI {@link InitialDirContext}. */
  @Autowired
  public LdapDirectoryConnector(final DirectoryEndpointSafetyValidator endpointValidator) {
    this(endpointValidator, InitialDirContext::new);
  }

  LdapDirectoryConnector(
      final DirectoryEndpointSafetyValidator endpointValidator,
      final DirContextFactory contextFactory) {
    this.endpointValidator = endpointValidator;
    this.contextFactory = contextFactory;
  }

  @Override
  public DirectoryConnectorType type() {
    return DirectoryConnectorType.LDAP;
  }

  @Override
  public String defaultEndpointUrl() {
    return "";
  }

  @Override
  public DirectoryConnectionTestResult testConnection(final DirectoryConnectorRuntimeConfig config) {
    long started = System.nanoTime();
    try {
      DirectoryFetchResult sample = executeSearch(config, SAMPLE_LIMIT, SAMPLE_LIMIT);
      long latencyMs = Math.max(1L, (System.nanoTime() - started) / 1_000_000L);
      return new DirectoryConnectionTestResult(
          config.connectorId(),
          type(),
          true,
          latencyMs,
          sample.departments().size(),
          sample.users().size(),
          "LDAP/AD 目录连接测试成功",
          Instant.now());
    } catch (ContactsException ex) {
      long latencyMs = Math.max(1L, (System.nanoTime() - started) / 1_000_000L);
      return new DirectoryConnectionTestResult(
          config.connectorId(), type(), false, latencyMs, 0, 0, ex.getMessage(), Instant.now());
    }
  }

  @Override
  public DirectoryFetchResult fetchDirectory(final DirectoryConnectorRuntimeConfig config) {
    return executeSearch(config, MAX_DEPT_RESULTS, MAX_USER_RESULTS);
  }

  /** Builds a validated JNDI environment map for LDAP/LDAPS binding. */
  Hashtable<String, String> buildEnvironment(final DirectoryConnectorRuntimeConfig config) {
    URI uri = endpointValidator.validateLdapEndpoint(config.endpointUrl());
    Hashtable<String, String> env = new Hashtable<>();
    env.put(Context.INITIAL_CONTEXT_FACTORY, LDAP_CONTEXT_FACTORY);
    env.put(Context.PROVIDER_URL, uri.toString());
    env.put(Context.REFERRAL, "ignore");
    env.put("com.sun.jndi.ldap.connect.timeout", CONNECT_TIMEOUT_MS);
    env.put("com.sun.jndi.ldap.read.timeout", READ_TIMEOUT_MS);
    if (config.appKeyOrBindDn() != null && !config.appKeyOrBindDn().isBlank()) {
      String bindDn =
          DirectoryEndpointSafetyValidator.validateLdapDn(config.appKeyOrBindDn(), "LDAP Bind DN");
      env.put(Context.SECURITY_AUTHENTICATION, "simple");
      env.put(Context.SECURITY_PRINCIPAL, bindDn);
      env.put(Context.SECURITY_CREDENTIALS, config.secret() == null ? "" : config.secret());
    } else {
      env.put(Context.SECURITY_AUTHENTICATION, "none");
    }
    return env;
  }

  /** Escapes an untrusted attribute value per RFC 4515 before inserting into an LDAP filter. */
  public static String escapeFilterValue(final String value) {
    return DirectoryEndpointSafetyValidator.escapeLdapFilterValue(value);
  }

  private DirectoryFetchResult executeSearch(
      final DirectoryConnectorRuntimeConfig config,
      final long maxDepts,
      final long maxUsers) {
    String baseDn =
        DirectoryEndpointSafetyValidator.validateLdapDn(config.baseDn(), "LDAP Base DN");
    String deptFilter =
        DirectoryEndpointSafetyValidator.validateLdapFilter(
            config.deptFilter(), DEFAULT_DEPT_FILTER);
    String userFilter =
        DirectoryEndpointSafetyValidator.validateLdapFilter(
            config.userFilter(), DEFAULT_USER_FILTER);
    Hashtable<String, String> env = buildEnvironment(config);

    DirContext context = null;
    try {
      context = contextFactory.open(env);
      List<DirectoryDepartmentRecord> departments =
          searchDepartments(context, baseDn, deptFilter, maxDepts);
      List<DirectoryUserRecord> users =
          searchUsers(context, baseDn, userFilter, config.fieldMapping(), maxUsers);
      return new DirectoryFetchResult(departments, users);
    } catch (ContactsException ex) {
      throw ex;
    } catch (NamingException ex) {
      throw DirectoryHttpConnectorSupport.remoteError("LDAP/AD 目录查询失败，请检查地址、凭据和 Base DN");
    } finally {
      closeQuietly(context);
    }
  }

  private static List<DirectoryDepartmentRecord> searchDepartments(
      final DirContext context,
      final String baseDn,
      final String deptFilter,
      final long countLimit)
      throws NamingException {
    SearchControls controls = new SearchControls();
    controls.setSearchScope(SearchControls.SUBTREE_SCOPE);
    controls.setCountLimit(countLimit);
    controls.setTimeLimit(SEARCH_TIME_LIMIT_MS);
    controls.setReturningAttributes(new String[] {"ou", "cn", "o", "entryUUID"});

    List<DirectoryDepartmentRecord> results = new ArrayList<>();
    NamingEnumeration<SearchResult> enumeration = null;
    try {
      enumeration = context.search(baseDn, deptFilter, controls);
      while (enumeration != null && enumeration.hasMore()) {
        SearchResult entry = enumeration.next();
        Attributes attrs = entry.getAttributes();
        String dn = entry.getNameInNamespace();
        String externalId = firstNonNull(attrValue(attrs, "entryUUID"), dn);
        String name =
            firstNonNull(attrValue(attrs, "ou"), attrValue(attrs, "cn"), attrValue(attrs, "o"));
        if (externalId == null || name == null) {
          continue;
        }
        results.add(new DirectoryDepartmentRecord(externalId, name, parentDn(dn, baseDn), null));
      }
    } finally {
      closeQuietly(enumeration);
    }
    return results;
  }

  private static List<DirectoryUserRecord> searchUsers(
      final DirContext context,
      final String baseDn,
      final String userFilter,
      final Map<String, String> fieldMapping,
      final long countLimit)
      throws NamingException {
    Set<String> attrsToReturn = new LinkedHashSet<>();
    attrsToReturn.addAll(
        List.of(
            "uid",
            "sAMAccountName",
            "userPrincipalName",
            "entryUUID",
            "cn",
            "displayName",
            "mail",
            "mobile",
            "telephoneNumber",
            "title",
            "department",
            "ou",
            "employeeNumber"));
    if (fieldMapping != null) {
      for (String mapped : fieldMapping.values()) {
        if (mapped != null && !mapped.isBlank()) {
          attrsToReturn.add(mapped.trim());
        }
      }
    }

    SearchControls controls = new SearchControls();
    controls.setSearchScope(SearchControls.SUBTREE_SCOPE);
    controls.setCountLimit(countLimit);
    controls.setTimeLimit(SEARCH_TIME_LIMIT_MS);
    controls.setReturningAttributes(attrsToReturn.toArray(String[]::new));

    List<DirectoryUserRecord> results = new ArrayList<>();
    NamingEnumeration<SearchResult> enumeration = null;
    try {
      enumeration = context.search(baseDn, userFilter, controls);
      while (enumeration != null && enumeration.hasMore()) {
        SearchResult entry = enumeration.next();
        Attributes attrs = entry.getAttributes();
        String dn = entry.getNameInNamespace();
        String externalId =
            firstNonNull(
                attrValue(attrs, "uid"),
                attrValue(attrs, "sAMAccountName"),
                attrValue(attrs, "entryUUID"),
                dn);
        String name =
            firstNonNull(
                mappedAttr(attrs, fieldMapping, "name", "displayName"),
                attrValue(attrs, "cn"),
                externalId);
        if (externalId == null || name == null) {
          continue;
        }
        String deptName =
            firstNonNull(
                mappedAttr(attrs, fieldMapping, "department", "department"),
                attrValue(attrs, "ou"));
        String jobTitle = mappedAttr(attrs, fieldMapping, "jobTitle", "title");
        String phone =
            firstNonNull(
                mappedAttr(attrs, fieldMapping, "phone", "mobile"),
                attrValue(attrs, "telephoneNumber"));
        String email = mappedAttr(attrs, fieldMapping, "email", "mail");
        String employeeNo = mappedAttr(attrs, fieldMapping, "employeeNo", "employeeNumber");
        results.add(
            new DirectoryUserRecord(
                externalId, name, parentDn(dn, baseDn), deptName, jobTitle, phone, email, employeeNo, true));
      }
    } finally {
      closeQuietly(enumeration);
    }
    return results;
  }

  private static String mappedAttr(
      final Attributes attrs,
      final Map<String, String> fieldMapping,
      final String logicalKey,
      final String defaultAttr)
      throws NamingException {
    String custom = fieldMapping == null ? null : fieldMapping.get(logicalKey);
    if (custom != null && !custom.isBlank()) {
      String value = attrValue(attrs, custom.trim());
      if (value != null) {
        return value;
      }
    }
    return attrValue(attrs, defaultAttr);
  }

  private static String attrValue(final Attributes attrs, final String name)
      throws NamingException {
    if (attrs == null || name == null) {
      return null;
    }
    Attribute attr = attrs.get(name);
    if (attr == null) {
      return null;
    }
    Object raw = attr.get();
    if (raw == null) {
      return null;
    }
    String text = raw.toString().trim();
    return text.isEmpty() ? null : text;
  }

  private static String parentDn(final String dn, final String baseDn) {
    if (dn == null || dn.equalsIgnoreCase(baseDn)) {
      return null;
    }
    int comma = dn.indexOf(',');
    if (comma < 0 || comma + 1 >= dn.length()) {
      return null;
    }
    String parent = dn.substring(comma + 1).trim();
    return parent.equalsIgnoreCase(baseDn) ? null : parent;
  }

  private static String firstNonNull(final String... values) {
    for (String value : values) {
      if (value != null && !value.isBlank()) {
        return value;
      }
    }
    return null;
  }

  private static void closeQuietly(final NamingEnumeration<?> enumeration) {
    if (enumeration != null) {
      try {
        enumeration.close();
      } catch (NamingException ignored) {
        // Ignore close cleanup failure.
      }
    }
  }

  private static void closeQuietly(final DirContext context) {
    if (context != null) {
      try {
        context.close();
      } catch (NamingException ignored) {
        // Ignore close cleanup failure.
      }
    }
  }

  /** Functional seam for opening JNDI directory contexts (enables deterministic unit tests). */
  @FunctionalInterface
  interface DirContextFactory {
    DirContext open(Hashtable<String, String> environment) throws NamingException;
  }
}
