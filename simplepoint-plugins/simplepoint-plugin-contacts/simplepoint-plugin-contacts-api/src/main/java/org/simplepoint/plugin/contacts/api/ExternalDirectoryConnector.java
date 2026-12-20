package org.simplepoint.plugin.contacts.api;

import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectionTestResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorRuntimeConfig;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorType;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryFetchResult;

/**
 * Service provider interface (SPI) for pulling organizational units and users from external
 * enterprise directory providers (WeCom, DingTalk, Feishu, LDAP/AD).
 *
 * <p>Implementations MUST execute all network I/O outside database transactions.
 */
public interface ExternalDirectoryConnector {

  /** Returns the connector type handled by this SPI implementation. */
  DirectoryConnectorType type();

  /** Returns the default remote base endpoint URL when none is configured. */
  String defaultEndpointUrl();

  /** Verifies credentials and endpoint reachability without persisting any directory records. */
  DirectoryConnectionTestResult testConnection(DirectoryConnectorRuntimeConfig config);

  /** Fetches normalized departments and users from the external enterprise directory. */
  DirectoryFetchResult fetchDirectory(DirectoryConnectorRuntimeConfig config);
}
