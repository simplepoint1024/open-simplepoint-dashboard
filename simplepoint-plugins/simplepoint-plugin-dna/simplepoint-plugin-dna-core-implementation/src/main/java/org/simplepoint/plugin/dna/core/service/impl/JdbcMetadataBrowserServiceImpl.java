package org.simplepoint.plugin.dna.core.service.impl;

import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.dna.core.api.repository.JdbcDriverDefinitionRepository;
import org.simplepoint.plugin.dna.core.api.service.JdbcDataSourceDefinitionService;
import org.simplepoint.plugin.dna.core.api.service.JdbcDialectManagementService;
import org.simplepoint.plugin.dna.core.api.service.JdbcMetadataBrowserService;
import org.simplepoint.plugin.dna.core.api.spi.JdbcDatabaseDialect;
import org.simplepoint.plugin.dna.core.api.vo.JdbcMetadataModels;
import org.simplepoint.plugin.dna.core.api.vo.JdbcMetadataRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

/**
 * Runtime JDBC metadata browsing and data preview service implementation.
 */
@Service
public class JdbcMetadataBrowserServiceImpl extends AbstractJdbcMetadataService
    implements JdbcMetadataBrowserService {

  private static final List<JdbcMetadataModels.Action> NAMESPACE_ACTIONS = List.of(
      JdbcMetadataModels.Action.REFRESH,
      JdbcMetadataModels.Action.CREATE_NAMESPACE,
      JdbcMetadataModels.Action.CREATE_TABLE,
      JdbcMetadataModels.Action.CREATE_VIEW,
      JdbcMetadataModels.Action.DROP_OBJECT
  );

  private static final List<JdbcMetadataModels.Action> VIEW_ACTIONS = List.of(
      JdbcMetadataModels.Action.REFRESH,
      JdbcMetadataModels.Action.PREVIEW_DATA,
      JdbcMetadataModels.Action.DROP_OBJECT
  );

  private static final List<JdbcMetadataModels.Action> COLUMN_ACTIONS = List.of(
      JdbcMetadataModels.Action.REFRESH,
      JdbcMetadataModels.Action.ALTER_COLUMN,
      JdbcMetadataModels.Action.DROP_COLUMN
  );

  /**
   * Creates the browser service implementation.
   *
   * @param dataSourceService datasource service
   * @param driverRepository driver repository
   * @param dialectManagementService dialect management service
   */
  public JdbcMetadataBrowserServiceImpl(
      final JdbcDataSourceDefinitionService dataSourceService,
      final JdbcDriverDefinitionRepository driverRepository,
      final JdbcDialectManagementService dialectManagementService
  ) {
    super(dataSourceService, driverRepository, dialectManagementService);
  }

  /** {@inheritDoc} */
  @Override
  public List<JdbcMetadataModels.TreeNode> children(
      final String dataSourceId,
      final JdbcMetadataRequests.PathRequest request
  ) {
    return withContext(dataSourceId, extractExplicitCatalog(request == null ? null : request.path()), context -> {
      ResolvedPath resolvedPath = resolvePath(normalizePath(request == null ? null : request.path()), context.supportContext());
      return switch (resolvedPath.leafType()) {
        case ROOT -> rootChildren(context);
        case DATABASE, CATALOG -> namespaceChildren(context, resolvedPath, true);
        case SCHEMA -> namespaceChildren(context, resolvedPath, false);
        case TABLE, VIEW -> columnChildren(context, resolvedPath);
        case COLUMN -> List.of();
      };
    });
  }

  /** {@inheritDoc} */
  @Override
  public JdbcMetadataModels.TableStructure structure(
      final String dataSourceId,
      final JdbcMetadataRequests.PathRequest request
  ) {
    return withContext(dataSourceId, extractExplicitCatalog(request == null ? null : request.path()), context -> {
      ResolvedPath tablePath = requireRelationPath(request == null ? null : request.path(), context.supportContext());
      List<JdbcMetadataModels.ColumnDefinition> columns =
          loadColumns(context, tablePath.catalog(), tablePath.schema(), tablePath.objectName());
      List<JdbcMetadataModels.ConstraintDefinition> constraints =
          context.dialect().loadConstraints(
              context.connection(),
              context.supportContext(),
              tablePath.catalog(),
              tablePath.schema(),
              tablePath.objectName()
          );
      List<JdbcMetadataModels.IndexDefinition> indexes =
          loadIndexes(context, tablePath.catalog(), tablePath.schema(), tablePath.objectName());
      String remarks =
          loadTableRemarks(context, tablePath.catalog(), tablePath.schema(), tablePath.objectName());
      return new JdbcMetadataModels.TableStructure(
          tablePath.path(),
          context.dialect().code(),
          context.dialect().name(),
          columns,
          constraints,
          indexes,
          remarks
      );
    });
  }

  /** {@inheritDoc} */
  @Override
  public List<String> schemas(final String dataSourceId) {
    return withContext(dataSourceId, null, context -> {
      Set<String> result = new LinkedHashSet<>();
      List<String> schemas = extractStringValues(
          context.dialect().loadSchemas(
              context.connection(),
              context.metaData(),
              context.supportContext(),
              context.supportContext().currentCatalog(),
              null
          ),
          "TABLE_SCHEM"
      );
      result.addAll(schemas);
      if (result.isEmpty()) {
        List<String> catalogs = extractStringValues(
            context.dialect().loadCatalogs(
                context.connection(),
                context.metaData(),
                context.supportContext(),
                null
            ),
            "TABLE_CAT"
        );
        result.addAll(catalogs);
      }
      return result.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    });
  }

  /** {@inheritDoc} */
  @Override
  public JdbcMetadataModels.TableDdl ddl(
      final String dataSourceId,
      final JdbcMetadataRequests.PathRequest request
  ) {
    return withContext(dataSourceId, extractExplicitCatalog(request == null ? null : request.path()), context -> {
      ResolvedPath tablePath = requireRelationPath(request == null ? null : request.path(), context.supportContext());
      String qualifiedName = context.dialect().qualifyName(
          tablePath.catalog(),
          tablePath.schema(),
          tablePath.objectName(),
          context.supportContext()
      );
      List<JdbcMetadataModels.ColumnDefinition> columns =
          loadColumns(context, tablePath.catalog(), tablePath.schema(), tablePath.objectName());
      List<JdbcMetadataModels.ConstraintDefinition> constraints =
          context.dialect().loadConstraints(
              context.connection(),
              context.supportContext(),
              tablePath.catalog(),
              tablePath.schema(),
              tablePath.objectName()
          );
      List<JdbcMetadataModels.IndexDefinition> indexes =
          loadIndexes(context, tablePath.catalog(), tablePath.schema(), tablePath.objectName());
      String ddl = tablePath.leafType() == JdbcMetadataModels.NodeType.VIEW
          ? buildViewDdl(context, tablePath, qualifiedName, columns)
          : buildTableDdl(context, qualifiedName, columns, constraints);
      List<String> indexDdls = tablePath.leafType() == JdbcMetadataModels.NodeType.TABLE
          ? buildIndexDdls(context, qualifiedName, constraints, indexes)
          : List.of();
      return new JdbcMetadataModels.TableDdl(
          tablePath.path(),
          context.dialect().code(),
          context.dialect().name(),
          ddl,
          indexDdls
      );
    });
  }

  /** {@inheritDoc} */
  @Override
  public List<JdbcMetadataModels.MetadataSearchHit> searchObjects(
      final String dataSourceId,
      final String keyword,
      final int limit
  ) {
    String needle = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    int bounded = Math.max(1, Math.min(limit <= 0 ? 50 : limit, 200));
    JdbcMetadataModels.SqlCompletionCatalog catalog = completionCatalog(dataSourceId);
    return catalog.relations().stream()
        .filter(relation -> {
          if (needle.isEmpty()) {
            return true;
          }
          String joined = relation.path().stream()
              .map(JdbcMetadataModels.PathSegment::name)
              .reduce((a, b) -> a + "." + b)
              .orElse("");
          return joined.toLowerCase(Locale.ROOT).contains(needle)
              || (relation.remarks() != null && relation.remarks().toLowerCase(Locale.ROOT).contains(needle));
        })
        .limit(bounded)
        .map(relation -> {
          String name = relation.path().isEmpty()
              ? ""
              : relation.path().get(relation.path().size() - 1).name();
          return new JdbcMetadataModels.MetadataSearchHit(
              relation.path(),
              relation.type(),
              name,
              relation.remarks()
          );
        })
        .toList();
  }

  /** {@inheritDoc} */
  @Override
  public JdbcMetadataModels.SqlCompletionCatalog completionCatalog(final String dataSourceId) {
    return withContext(dataSourceId, null, context -> {
      JdbcDatabaseDialect.MetadataResult metadata = context.dialect().loadTables(
          context.connection(),
          context.metaData(),
          context.supportContext(),
          null,
          null,
          null,
          List.of("TABLE", "VIEW")
      );
      Map<String, JdbcMetadataModels.SqlCompletionRelation> relations = new LinkedHashMap<>();
      for (List<Object> row : metadata.rows()) {
        String relationName = stringValue(metadata, row, "TABLE_NAME");
        if (relationName == null) {
          continue;
        }
        String catalog = stringValue(metadata, row, "TABLE_CAT");
        String schema = stringValue(metadata, row, "TABLE_SCHEM");
        String tableType = stringValue(metadata, row, "TABLE_TYPE");
        JdbcMetadataModels.NodeType relationType = "VIEW".equalsIgnoreCase(tableType)
            ? JdbcMetadataModels.NodeType.VIEW
            : JdbcMetadataModels.NodeType.TABLE;
        List<JdbcMetadataModels.PathSegment> path = new ArrayList<>();
        if (catalog != null) {
          path.add(new JdbcMetadataModels.PathSegment(context.dialect().catalogNodeType(), catalog));
        }
        if (schema != null) {
          path.add(new JdbcMetadataModels.PathSegment(JdbcMetadataModels.NodeType.SCHEMA, schema));
        }
        path.add(new JdbcMetadataModels.PathSegment(relationType, relationName));
        String pathKey = key(path);
        relations.putIfAbsent(pathKey, new JdbcMetadataModels.SqlCompletionRelation(
            path,
            relationType,
            stringValue(metadata, row, "REMARKS")
        ));
      }
      List<JdbcMetadataModels.SqlCompletionRelation> sortedRelations = relations.values().stream()
          .sorted(Comparator.comparing(
              relation -> key(relation.path()),
              String.CASE_INSENSITIVE_ORDER
          ))
          .toList();
      return new JdbcMetadataModels.SqlCompletionCatalog(
          context.dialect().code(),
          context.dialect().name(),
          context.dialect().resolveIdentifierQuoteString(context.supportContext()),
          context.supportContext().currentCatalog(),
          context.supportContext().currentSchema(),
          sortedRelations
      );
    });
  }

  /** {@inheritDoc} */
  @Override
  public JdbcMetadataModels.DataPreviewPage preview(
      final String dataSourceId,
      final JdbcMetadataRequests.PathRequest request,
      final Pageable pageable
  ) {
    return withContext(dataSourceId, extractExplicitCatalog(request == null ? null : request.path()), context -> {
      if (!context.dialect().supportsDataPreview()) {
        throw new IllegalStateException("当前方言不支持数据预览");
      }
      ResolvedPath tablePath = requireRelationPath(request == null ? null : request.path(), context.supportContext());
      int pageSize = pageable == null || !pageable.isPaged() ? 20 : pageable.getPageSize();
      int pageNumber = pageable == null || !pageable.isPaged() ? 0 : pageable.getPageNumber();
      long offset = (long) pageNumber * pageSize;
      String qualifiedName = context.dialect().qualifyName(
          tablePath.catalog(),
          tablePath.schema(),
          tablePath.objectName(),
          context.supportContext()
      );
      String previewSql = context.dialect().buildPreviewSql(qualifiedName, offset, pageSize);
      String countSql = context.dialect().buildPreviewCountSql(qualifiedName);
      List<Map<String, Object>> content = new ArrayList<>();
      List<String> columns = List.of();
      try (Statement countStatement = context.connection().createStatement();
           ResultSet countResultSet = countStatement.executeQuery(countSql);
           Statement previewStatement = context.connection().createStatement();
           ResultSet resultSet = previewStatement.executeQuery(previewSql)) {
        ResultSetMetaData metaData = resultSet.getMetaData();
        List<String> columnNames = new ArrayList<>(metaData.getColumnCount());
        for (int index = 1; index <= metaData.getColumnCount(); index++) {
          columnNames.add(metaData.getColumnLabel(index));
        }
        while (resultSet.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          for (int index = 1; index <= metaData.getColumnCount(); index++) {
            row.put(columnNames.get(index - 1), resultSet.getObject(index));
          }
          content.add(row);
        }
        columns = List.copyOf(columnNames);
        long total = countResultSet.next() ? countResultSet.getLong(1) : 0L;
        return new JdbcMetadataModels.DataPreviewPage(columns, List.copyOf(content), total, pageNumber, pageSize);
      }
    });
  }

  private List<JdbcMetadataModels.TreeNode> rootChildren(final RuntimeContext context) throws SQLException {
    List<String> catalogs = extractStringValues(
        context.dialect().loadCatalogs(
            context.connection(),
            context.metaData(),
            context.supportContext(),
            null
        ),
        "TABLE_CAT"
    );
    if (!catalogs.isEmpty()) {
      return catalogs.stream()
          .map(name -> namespaceNode(context, List.of(), context.dialect().catalogNodeType(), name))
          .sorted(treeNodeComparator())
          .toList();
    }
    List<String> schemas = extractStringValues(
        context.dialect().loadSchemas(
            context.connection(),
            context.metaData(),
            context.supportContext(),
            context.supportContext().currentCatalog(),
            null
        ),
        "TABLE_SCHEM"
    );
    if (!schemas.isEmpty()) {
      return schemas.stream()
          .map(name -> namespaceNode(context, List.of(), JdbcMetadataModels.NodeType.SCHEMA, name))
          .sorted(treeNodeComparator())
          .toList();
    }
    return relationNodes(
        context,
        List.of(),
        context.supportContext().currentCatalog(),
        context.supportContext().currentSchema()
    );
  }

  private List<JdbcMetadataModels.TreeNode> namespaceChildren(
      final RuntimeContext context,
      final ResolvedPath parentPath,
      final boolean allowSchemaChildren
  ) throws SQLException {
    String catalog = firstNonBlank(parentPath.catalog(), context.supportContext().currentCatalog());
    if (allowSchemaChildren) {
      List<String> schemas = extractStringValues(
          context.dialect().loadSchemas(
              context.connection(),
              context.metaData(),
              context.supportContext(),
              catalog,
              null
          ),
          "TABLE_SCHEM"
      );
      if (!schemas.isEmpty()) {
        return schemas.stream()
            .map(name -> namespaceNode(context, parentPath.path(), JdbcMetadataModels.NodeType.SCHEMA, name))
            .sorted(treeNodeComparator())
            .toList();
      }
    }
    return relationNodes(
        context,
        parentPath.path(),
        catalog,
        firstNonBlank(parentPath.schema(), context.supportContext().currentSchema())
    );
  }

  private List<JdbcMetadataModels.TreeNode> columnChildren(
      final RuntimeContext context,
      final ResolvedPath tablePath
  ) throws SQLException {
    return loadColumns(context, tablePath.catalog(), tablePath.schema(), tablePath.objectName()).stream()
        .map(column -> new JdbcMetadataModels.TreeNode(
            key(append(tablePath.path(), new JdbcMetadataModels.PathSegment(JdbcMetadataModels.NodeType.COLUMN, column.name()))),
            column.name(),
            JdbcMetadataModels.NodeType.COLUMN,
            typeLabel(JdbcMetadataModels.NodeType.COLUMN),
            append(tablePath.path(), new JdbcMetadataModels.PathSegment(JdbcMetadataModels.NodeType.COLUMN, column.name())),
            true,
            COLUMN_ACTIONS,
            displayType(column),
            column.nullable(),
            column.defaultValue(),
            column.remarks()
        ))
        .toList();
  }

  private List<JdbcMetadataModels.TreeNode> relationNodes(
      final RuntimeContext context,
      final List<JdbcMetadataModels.PathSegment> parentPath,
      final String catalog,
      final String schema
  ) throws SQLException {
    List<JdbcMetadataModels.TreeNode> nodes = new ArrayList<>();
    JdbcDatabaseDialect.MetadataResult metadata = context.dialect().loadTables(
        context.connection(),
        context.metaData(),
        context.supportContext(),
        catalog,
        exactMetadataPattern(context, schema),
        "%",
        List.of("TABLE", "VIEW")
    );
    for (List<Object> row : metadata.rows()) {
      String tableName = stringValue(metadata, row, "TABLE_NAME");
      if (tableName == null) {
        continue;
      }
      String tableType = stringValue(metadata, row, "TABLE_TYPE");
      JdbcMetadataModels.NodeType type = "VIEW".equalsIgnoreCase(tableType)
          ? JdbcMetadataModels.NodeType.VIEW
          : JdbcMetadataModels.NodeType.TABLE;
      List<JdbcMetadataModels.PathSegment> path = append(parentPath, new JdbcMetadataModels.PathSegment(type, tableName));
      nodes.add(new JdbcMetadataModels.TreeNode(
          key(path),
          tableName,
          type,
          typeLabel(type),
          path,
          false,
          JdbcMetadataModels.NodeType.VIEW.equals(type) ? VIEW_ACTIONS : tableActions(context),
          null,
          null,
          null,
          stringValue(metadata, row, "REMARKS")
      ));
    }
    return nodes.stream().sorted(treeNodeComparator()).toList();
  }

  private List<JdbcMetadataModels.Action> tableActions(final RuntimeContext context) {
    List<JdbcMetadataModels.Action> actions = new ArrayList<>();
    actions.add(JdbcMetadataModels.Action.REFRESH);
    actions.add(JdbcMetadataModels.Action.PREVIEW_DATA);
    actions.add(JdbcMetadataModels.Action.ADD_COLUMN);
    actions.add(JdbcMetadataModels.Action.ALTER_COLUMN);
    actions.add(JdbcMetadataModels.Action.DROP_COLUMN);
    if (context.dialect().supportsConstraintManagement()) {
      actions.add(JdbcMetadataModels.Action.ADD_CONSTRAINT);
      actions.add(JdbcMetadataModels.Action.DROP_CONSTRAINT);
    }
    actions.add(JdbcMetadataModels.Action.DROP_OBJECT);
    return List.copyOf(actions);
  }

  private JdbcMetadataModels.TreeNode namespaceNode(
      final RuntimeContext context,
      final List<JdbcMetadataModels.PathSegment> parentPath,
      final JdbcMetadataModels.NodeType type,
      final String name
  ) {
    final List<JdbcMetadataModels.PathSegment> path = append(parentPath, new JdbcMetadataModels.PathSegment(type, name));
    List<JdbcMetadataModels.Action> actions = new ArrayList<>();
    actions.add(JdbcMetadataModels.Action.REFRESH);
    if (canCreateNamespaceBelow(context.dialect(), type)) {
      actions.add(JdbcMetadataModels.Action.CREATE_NAMESPACE);
    }
    actions.add(JdbcMetadataModels.Action.CREATE_TABLE);
    actions.add(JdbcMetadataModels.Action.CREATE_VIEW);
    if (context.dialect().supportsNamespaceDrop(type)) {
      actions.add(JdbcMetadataModels.Action.DROP_OBJECT);
    }
    return new JdbcMetadataModels.TreeNode(
        key(path),
        name,
        type,
        typeLabel(type),
        path,
        false,
        List.copyOf(actions),
        null,
        null,
        null,
        null
    );
  }

  private List<JdbcMetadataModels.ColumnDefinition> loadColumns(
      final RuntimeContext context,
      final String catalog,
      final String schema,
      final String tableName
  ) throws SQLException {
    List<JdbcMetadataModels.ColumnDefinition> columns = new ArrayList<>();
    JdbcDatabaseDialect.MetadataResult metadata = context.dialect().loadColumns(
        context.connection(),
        context.metaData(),
        context.supportContext(),
        catalog,
        exactMetadataPattern(context, schema),
        exactMetadataPattern(context, tableName),
        "%"
    );
    for (List<Object> row : metadata.rows()) {
      String columnName = stringValue(metadata, row, "COLUMN_NAME");
      if (columnName == null) {
        continue;
      }
      columns.add(new JdbcMetadataModels.ColumnDefinition(
          columnName,
          stringValue(metadata, row, "TYPE_NAME"),
          integerValue(metadata, row, "COLUMN_SIZE"),
          integerValue(metadata, row, "DECIMAL_DIGITS"),
          nullableValue(metadata, row, "NULLABLE"),
          stringValue(metadata, row, "COLUMN_DEF"),
          parseYesNo(stringValue(metadata, row, "IS_AUTOINCREMENT")),
          stringValue(metadata, row, "REMARKS")
      ));
    }
    return columns;
  }

  private List<JdbcMetadataModels.IndexDefinition> loadIndexes(
      final RuntimeContext context,
      final String catalog,
      final String schema,
      final String tableName
  ) {
    Map<String, IndexAccumulator> accumulators = new LinkedHashMap<>();
    try (ResultSet rs = context.metaData().getIndexInfo(
        context.dialect().metadataCatalog(catalog, context.supportContext()),
        context.dialect().metadataSchema(schema, context.supportContext()),
        tableName,
        false,
        true
    )) {
      while (rs.next()) {
        short indexType = rs.getShort("TYPE");
        if (indexType == DatabaseMetaData.tableIndexStatistic) {
          continue;
        }
        String indexName = rs.getString("INDEX_NAME");
        String columnName = rs.getString("COLUMN_NAME");
        if (indexName == null || indexName.isBlank() || columnName == null || columnName.isBlank()) {
          continue;
        }
        boolean nonUnique = rs.getBoolean("NON_UNIQUE");
        short ordinal = rs.getShort("ORDINAL_POSITION");
        IndexAccumulator acc = accumulators.computeIfAbsent(
            indexName,
            key -> new IndexAccumulator(key, !nonUnique, mapIndexType(indexType))
        );
        acc.columns.add(new IndexedColumn(ordinal, columnName));
      }
    } catch (SQLException | RuntimeException ignored) {
      return List.of();
    }
    return accumulators.values().stream()
        .map(acc -> {
          List<String> cols = acc.columns.stream()
              .sorted(Comparator.comparingInt(IndexedColumn::ordinal))
              .map(IndexedColumn::name)
              .distinct()
              .toList();
          return new JdbcMetadataModels.IndexDefinition(acc.name, acc.unique, cols, acc.type);
        })
        .toList();
  }

  private String loadTableRemarks(
      final RuntimeContext context,
      final String catalog,
      final String schema,
      final String tableName
  ) {
    try {
      JdbcDatabaseDialect.MetadataResult tables = context.dialect().loadTables(
          context.connection(),
          context.metaData(),
          context.supportContext(),
          catalog,
          exactMetadataPattern(context, schema),
          exactMetadataPattern(context, tableName),
          List.of("TABLE", "VIEW")
      );
      if (!tables.rows().isEmpty()) {
        return stringValue(tables, tables.rows().get(0), "REMARKS");
      }
    } catch (SQLException | RuntimeException ignored) {
      // Optional metadata; never fail structure lookup on remarks.
    }
    return null;
  }

  private String buildTableDdl(
      final RuntimeContext context,
      final String qualifiedName,
      final List<JdbcMetadataModels.ColumnDefinition> columns,
      final List<JdbcMetadataModels.ConstraintDefinition> constraints
  ) {
    List<String> lines = new ArrayList<>();
    for (JdbcMetadataModels.ColumnDefinition col : columns) {
      StringBuilder line = new StringBuilder();
      line.append("  ").append(context.dialect().quoteIdentifier(col.name(), context.supportContext()));
      line.append(' ').append(displayType(col));
      if (Boolean.FALSE.equals(col.nullable())) {
        line.append(" NOT NULL");
      }
      if (col.defaultValue() != null && !col.defaultValue().isBlank()) {
        line.append(" DEFAULT ").append(col.defaultValue().trim());
      }
      lines.add(line.toString());
    }
    for (JdbcMetadataModels.ConstraintDefinition constraint : constraints) {
      if (constraint.type() == JdbcMetadataModels.ConstraintType.PRIMARY_KEY
          && constraint.columns() != null && !constraint.columns().isEmpty()) {
        String cols = constraint.columns().stream()
            .map(c -> context.dialect().quoteIdentifier(c, context.supportContext()))
            .reduce((a, b) -> a + ", " + b)
            .orElse("");
        String prefix = constraint.name() != null && !constraint.name().isBlank()
            ? "  CONSTRAINT " + context.dialect().quoteIdentifier(constraint.name(), context.supportContext()) + " "
            : "  ";
        lines.add(prefix + "PRIMARY KEY (" + cols + ")");
      } else if (constraint.type() == JdbcMetadataModels.ConstraintType.UNIQUE
          && constraint.columns() != null && !constraint.columns().isEmpty()) {
        String cols = constraint.columns().stream()
            .map(c -> context.dialect().quoteIdentifier(c, context.supportContext()))
            .reduce((a, b) -> a + ", " + b)
            .orElse("");
        String prefix = constraint.name() != null && !constraint.name().isBlank()
            ? "  CONSTRAINT " + context.dialect().quoteIdentifier(constraint.name(), context.supportContext()) + " "
            : "  ";
        lines.add(prefix + "UNIQUE (" + cols + ")");
      } else if (constraint.type() == JdbcMetadataModels.ConstraintType.FOREIGN_KEY
          && constraint.columns() != null && !constraint.columns().isEmpty()
          && constraint.reference() != null && constraint.reference().tablePath() != null
          && !constraint.reference().tablePath().isEmpty()) {
        String localCols = constraint.columns().stream()
            .map(c -> context.dialect().quoteIdentifier(c, context.supportContext()))
            .reduce((a, b) -> a + ", " + b)
            .orElse("");
        String refTable = constraint.reference().tablePath().stream()
            .map(seg -> context.dialect().quoteIdentifier(seg.name(), context.supportContext()))
            .reduce((a, b) -> a + "." + b)
            .orElse("");
        String refCols = constraint.reference().columns() == null ? ""
            : constraint.reference().columns().stream()
                .map(c -> context.dialect().quoteIdentifier(c, context.supportContext()))
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
        String prefix = constraint.name() != null && !constraint.name().isBlank()
            ? "  CONSTRAINT " + context.dialect().quoteIdentifier(constraint.name(), context.supportContext()) + " "
            : "  ";
        lines.add(prefix + "FOREIGN KEY (" + localCols + ") REFERENCES " + refTable + " (" + refCols + ")");
      } else if (constraint.type() == JdbcMetadataModels.ConstraintType.CHECK
          && constraint.checkExpression() != null && !constraint.checkExpression().isBlank()) {
        String prefix = constraint.name() != null && !constraint.name().isBlank()
            ? "  CONSTRAINT " + context.dialect().quoteIdentifier(constraint.name(), context.supportContext()) + " "
            : "  ";
        lines.add(prefix + "CHECK (" + constraint.checkExpression().trim() + ")");
      }
    }
    return "CREATE TABLE " + qualifiedName + " (\n" + String.join(",\n", lines) + "\n);";
  }

  private String buildViewDdl(
      final RuntimeContext context,
      final ResolvedPath tablePath,
      final String qualifiedName,
      final List<JdbcMetadataModels.ColumnDefinition> columns
  ) {
    String dialectCode = context.dialect().code() == null ? "" : context.dialect().code().toLowerCase(Locale.ROOT);
    if (dialectCode.contains("postgres") || dialectCode.contains("kingbase") || dialectCode.contains("gauss")) {
      try (var ps = context.connection().prepareStatement(
          "SELECT pg_get_viewdef(c.oid, true) FROM pg_class c "
              + "JOIN pg_namespace n ON n.oid = c.relnamespace "
              + "WHERE c.relname = ? AND (? IS NULL OR n.nspname = ?)")) {
        ps.setString(1, tablePath.objectName());
        ps.setString(2, tablePath.schema());
        ps.setString(3, tablePath.schema());
        try (ResultSet rs = ps.executeQuery()) {
          if (rs.next()) {
            String def = rs.getString(1);
            if (def != null && !def.isBlank()) {
              return "CREATE OR REPLACE VIEW " + qualifiedName + " AS\n" + def.trim();
            }
          }
        }
      } catch (SQLException ignored) {
        // Fall back to column projection below.
      }
    }
    String colList = columns.stream()
        .map(c -> context.dialect().quoteIdentifier(c.name(), context.supportContext()))
        .reduce((a, b) -> a + ", " + b)
        .orElse("*");
    return "-- View definition reconstructed from metadata\nCREATE VIEW " + qualifiedName
        + " (" + colList + ") AS\nSELECT " + colList + "\nFROM ...;";
  }

  private List<String> buildIndexDdls(
      final RuntimeContext context,
      final String qualifiedName,
      final List<JdbcMetadataModels.ConstraintDefinition> constraints,
      final List<JdbcMetadataModels.IndexDefinition> indexes
  ) {
    Set<String> constraintNames = new LinkedHashSet<>();
    for (JdbcMetadataModels.ConstraintDefinition c : constraints) {
      if (c.name() != null && !c.name().isBlank()) {
        constraintNames.add(c.name().toLowerCase(Locale.ROOT));
      }
    }
    List<String> ddls = new ArrayList<>();
    for (JdbcMetadataModels.IndexDefinition idx : indexes) {
      if (idx.name() == null || idx.columns().isEmpty()) {
        continue;
      }
      if (constraintNames.contains(idx.name().toLowerCase(Locale.ROOT))) {
        continue;
      }
      String cols = idx.columns().stream()
          .map(c -> context.dialect().quoteIdentifier(c, context.supportContext()))
          .reduce((a, b) -> a + ", " + b)
          .orElse("");
      ddls.add("CREATE " + (idx.unique() ? "UNIQUE " : "") + "INDEX "
          + context.dialect().quoteIdentifier(idx.name(), context.supportContext())
          + " ON " + qualifiedName + " (" + cols + ");");
    }
    return List.copyOf(ddls);
  }

  private static String mapIndexType(final short type) {
    return switch (type) {
      case DatabaseMetaData.tableIndexClustered -> "CLUSTERED";
      case DatabaseMetaData.tableIndexHashed -> "HASH";
      case DatabaseMetaData.tableIndexOther -> "BTREE/OTHER";
      default -> "OTHER";
    };
  }

  private record IndexedColumn(int ordinal, String name) {}

  private static final class IndexAccumulator {
    private final String name;
    private final boolean unique;
    private final String type;
    private final List<IndexedColumn> columns = new ArrayList<>();

    private IndexAccumulator(final String name, final boolean unique, final String type) {
      this.name = name;
      this.unique = unique;
      this.type = type;
    }
  }
}
