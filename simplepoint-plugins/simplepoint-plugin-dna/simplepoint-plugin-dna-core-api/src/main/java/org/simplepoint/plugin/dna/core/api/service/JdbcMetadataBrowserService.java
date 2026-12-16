package org.simplepoint.plugin.dna.core.api.service;

import java.util.List;
import org.simplepoint.plugin.dna.core.api.vo.JdbcMetadataModels;
import org.simplepoint.plugin.dna.core.api.vo.JdbcMetadataRequests;
import org.springframework.data.domain.Pageable;

/**
 * Service contract for runtime JDBC metadata browsing and paged data preview.
 */
public interface JdbcMetadataBrowserService {

  /**
   * Lists metadata tree children for the supplied datasource and parent path.
   *
   * @param dataSourceId datasource id
   * @param request parent path request
   * @return child tree nodes
   */
  List<JdbcMetadataModels.TreeNode> children(String dataSourceId, JdbcMetadataRequests.PathRequest request);

  /**
   * Returns detailed table/view structure information.
   *
   * @param dataSourceId datasource id
   * @param request table path request
   * @return structure details
   */
  JdbcMetadataModels.TableStructure structure(String dataSourceId, JdbcMetadataRequests.PathRequest request);

  /**
   * Returns the compact relation catalog used by contextual SQL completion.
   *
   * @param dataSourceId datasource id
   * @return completion catalog
   */
  JdbcMetadataModels.SqlCompletionCatalog completionCatalog(String dataSourceId);

  /**
   * Returns paged table/view data preview.
   *
   * @param dataSourceId datasource id
   * @param request table path request
   * @param pageable paging arguments
   * @return preview page
   */
  JdbcMetadataModels.DataPreviewPage preview(
      String dataSourceId,
      JdbcMetadataRequests.PathRequest request,
      Pageable pageable
  );

  /**
   * Lists visible schemas/namespaces for the datasource (used by SQL console schema pickers).
   */
  default List<String> schemas(final String dataSourceId) {
    return List.of();
  }

  /**
   * Generates a CREATE TABLE / CREATE VIEW DDL representation (plus index DDLs) for a relation.
   */
  default JdbcMetadataModels.TableDdl ddl(
      final String dataSourceId, final JdbcMetadataRequests.PathRequest request) {
    throw new UnsupportedOperationException("当前服务实现不支持生成 DDL");
  }

  /**
   * Searches tables and views across the datasource matching {@code keyword}.
   */
  default List<JdbcMetadataModels.MetadataSearchHit> searchObjects(
      final String dataSourceId, final String keyword, final int limit) {
    return List.of();
  }
}
