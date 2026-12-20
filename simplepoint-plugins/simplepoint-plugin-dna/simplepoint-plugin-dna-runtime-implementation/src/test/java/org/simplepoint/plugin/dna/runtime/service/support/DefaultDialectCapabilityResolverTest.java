package org.simplepoint.plugin.dna.runtime.service.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.dna.runtime.api.dialect.CapabilitySupportLevel;
import org.simplepoint.plugin.dna.runtime.api.dialect.DatabaseIdentity;
import org.simplepoint.plugin.dna.runtime.api.dialect.DialectCapabilityDescriptor;
import org.simplepoint.plugin.dna.runtime.api.dialect.DialectCapabilityProvider;
import org.simplepoint.plugin.dna.runtime.api.dialect.DialectOperation;
import org.simplepoint.plugin.dna.runtime.api.dialect.DialectSupportTier;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeErrorCode;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.service.schema.DmRuntimeSchemaDialect;
import org.simplepoint.plugin.dna.runtime.service.schema.KingbaseRuntimeSchemaDialect;
import org.simplepoint.plugin.dna.runtime.service.schema.MysqlRuntimeSchemaDialect;
import org.simplepoint.plugin.dna.runtime.service.schema.OracleRuntimeSchemaDialect;
import org.simplepoint.plugin.dna.runtime.service.schema.PhysicalSchemaSnapshotCodec;
import org.simplepoint.plugin.dna.runtime.service.schema.PostgresqlRuntimeSchemaDialect;
import org.simplepoint.plugin.dna.runtime.service.schema.SqlServerRuntimeSchemaDialect;

class DefaultDialectCapabilityResolverTest {

  private static final DatabaseIdentity DATABASE =
      new DatabaseIdentity("ExampleDB", "1.0", 1, 0);

  @Test
  void requiresExactlyOneVersionAwareProvider() {
    DefaultDialectCapabilityResolver empty = new DefaultDialectCapabilityResolver(List.of());
    assertThatThrownBy(() -> empty.resolve(DATABASE))
        .isInstanceOfSatisfying(DnaRuntimeException.class, exception ->
            assertThat(exception.errorCode())
                .isEqualTo(DnaRuntimeErrorCode.DIALECT_CAPABILITY_UNKNOWN));

    DialectCapabilityProvider provider = provider("example");
    DialectCapabilityDescriptor descriptor =
        new DefaultDialectCapabilityResolver(List.of(provider)).resolve(DATABASE);
    assertThat(descriptor.dialectId()).isEqualTo("example");

    DefaultDialectCapabilityResolver ambiguous =
        new DefaultDialectCapabilityResolver(List.of(provider, provider("duplicate")));
    assertThatThrownBy(() -> ambiguous.resolve(DATABASE))
        .isInstanceOf(DnaRuntimeException.class);
  }

  @Test
  void resolvesAllSixExecutableDialectsWithSupportedTierAndAccurateCapabilities() {
    PhysicalSchemaSnapshotCodec codec =
        new PhysicalSchemaSnapshotCodec(new ObjectMapper().findAndRegisterModules());
    DefaultDialectCapabilityResolver resolver = new DefaultDialectCapabilityResolver(List.of(
        new PostgresqlRuntimeSchemaDialect(codec),
        new MysqlRuntimeSchemaDialect(codec),
        new KingbaseRuntimeSchemaDialect(codec),
        new DmRuntimeSchemaDialect(codec),
        new OracleRuntimeSchemaDialect(codec),
        new SqlServerRuntimeSchemaDialect(codec)));

    DialectCapabilityDescriptor pg =
        resolver.resolve(new DatabaseIdentity("PostgreSQL", "15.4", 15, 4));
    assertThat(pg.dialectId()).isEqualTo("postgresql");
    assertThat(pg.supportTier()).isEqualTo(DialectSupportTier.SUPPORTED);

    DialectCapabilityDescriptor mysql =
        resolver.resolve(new DatabaseIdentity("MySQL", "8.0.36", 8, 0));
    assertThat(mysql.dialectId()).isEqualTo("mysql");
    assertThat(mysql.supportTier()).isEqualTo(DialectSupportTier.SUPPORTED);

    DialectCapabilityDescriptor kingbase =
        resolver.resolve(new DatabaseIdentity("KingbaseES", "V008R006", 8, 6));
    assertThat(kingbase.dialectId()).isEqualTo("kingbase");
    assertThat(kingbase.supportTier()).isEqualTo(DialectSupportTier.SUPPORTED);
    kingbase.requireSupported(DialectOperation.CREATE_NAMESPACE);
    kingbase.requireSupported(DialectOperation.DROP_TABLE);
    kingbase.requireSupported(DialectOperation.TRANSACTIONAL_DDL);
    kingbase.requireSupported(DialectOperation.DML_RETURNING);

    DialectCapabilityDescriptor dm =
        resolver.resolve(new DatabaseIdentity("DM DBMS", "8.1.3", 8, 1));
    assertThat(dm.dialectId()).isEqualTo("dm");
    assertThat(dm.supportTier()).isEqualTo(DialectSupportTier.SUPPORTED);
    dm.requireSupported(DialectOperation.CREATE_TABLE);
    dm.requireSupported(DialectOperation.DROP_TABLE);
    dm.requireSupported(DialectOperation.ADD_COLUMN);
    assertThat(dm.capabilities().get(DialectOperation.TRANSACTIONAL_DDL).supportLevel())
        .isEqualTo(CapabilitySupportLevel.SUPPORTED_WITH_LIMITS);

    DialectCapabilityDescriptor oracle =
        resolver.resolve(new DatabaseIdentity("Oracle", "19.21.0.0.0", 19, 21));
    assertThat(oracle.dialectId()).isEqualTo("oracle");
    assertThat(oracle.supportTier()).isEqualTo(DialectSupportTier.SUPPORTED);
    oracle.requireSupported(DialectOperation.CREATE_TABLE);
    oracle.requireSupported(DialectOperation.DROP_TABLE);
    oracle.requireSupported(DialectOperation.DML_RETURNING);
    assertThat(oracle.capabilities().get(DialectOperation.CREATE_NAMESPACE).supportLevel())
        .isEqualTo(CapabilitySupportLevel.UNSUPPORTED);

    DialectCapabilityDescriptor sqlServer =
        resolver.resolve(new DatabaseIdentity("Microsoft SQL Server", "15.00.4360", 15, 0));
    assertThat(sqlServer.dialectId()).isEqualTo("sqlserver");
    assertThat(sqlServer.supportTier()).isEqualTo(DialectSupportTier.SUPPORTED);
    sqlServer.requireSupported(DialectOperation.CREATE_NAMESPACE);
    sqlServer.requireSupported(DialectOperation.DROP_TABLE);
    sqlServer.requireSupported(DialectOperation.TRANSACTIONAL_DDL);
    assertThat(sqlServer.capabilities().get(DialectOperation.DML_RETURNING).supportLevel())
        .isEqualTo(CapabilitySupportLevel.SUPPORTED_WITH_LIMITS);
  }

  private static DialectCapabilityProvider provider(final String dialectId) {
    return new DialectCapabilityProvider() {
      @Override
      public boolean supports(final DatabaseIdentity database) {
        return true;
      }

      @Override
      public DialectCapabilityDescriptor describe(final DatabaseIdentity database) {
        return new DialectCapabilityDescriptor(
            dialectId,
            database,
            DialectSupportTier.EXPERIMENTAL,
            Map.of()
        );
      }
    };
  }
}
