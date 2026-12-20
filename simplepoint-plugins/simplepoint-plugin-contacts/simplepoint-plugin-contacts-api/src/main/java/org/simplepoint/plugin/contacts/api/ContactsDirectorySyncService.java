package org.simplepoint.plugin.contacts.api;

import java.util.Map;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectionTestResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorCapabilitiesView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorInput;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncExecutionView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncLogView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Tenant-isolated management and execution service for external enterprise directory connectors. */
public interface ContactsDirectorySyncService {

  /** Returns server-derived directory connector capabilities for the current organization tenant. */
  DirectoryConnectorCapabilitiesView capabilities();

  /** Queries tenant-owned directory connectors using DB-bounded pagination and column filters. */
  Page<DirectoryConnectorView> queryConnectorsPage(Map<String, String> filters, Pageable pageable);

  /** Reads one tenant-owned directory connector with masked credentials. */
  DirectoryConnectorView getConnector(String id);

  /** Creates a new tenant-owned external directory connector with encrypted credentials. */
  DirectoryConnectorView createConnector(DirectoryConnectorInput input);

  /** Updates an existing tenant-owned external directory connector. */
  DirectoryConnectorView updateConnector(String id, DirectoryConnectorInput input);

  /** Soft-deletes a tenant-owned external directory connector. */
  void deleteConnector(String id);

  /** Executes a live connectivity probe strictly outside any database transaction. */
  DirectoryConnectionTestResult testConnection(String id);

  /** Runs a non-mutating dry-run fetch and diff preview against existing external contacts. */
  DirectorySyncExecutionView previewSync(String id);

  /** Executes synchronization according to connector sync mode, merging idempotently when live. */
  DirectorySyncExecutionView executeSync(String id);

  /** Queries tenant-owned directory sync execution logs with DB-bounded pagination. */
  Page<DirectorySyncLogView> querySyncLogsPage(
      String connectorId, Map<String, String> filters, Pageable pageable);
}
