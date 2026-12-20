package org.simplepoint.plugin.dna.federation.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.dna.federation.api.constants.DnaDictionaryCodes;

/** Authoritative domain dictionary metadata for the DNA federation module. */
public final class DnaDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "dna-federation",
          "dna-federation-domain-dictionaries",
          "1",
          370,
          List.of(
              new DictionaryDeclaration(
                  DnaDictionaryCodes.QUERY_AUDIT_STATUS,
                  "联邦查询审计状态",
                  "DNA 联邦查询审计记录的执行结果状态",
                  130,
                  List.of(
                      item("SUCCESS", "成功", "dna.queryAudit.status.SUCCESS", 10),
                      item("SUCCEEDED", "成功", "dna.queryAudit.status.SUCCEEDED", 20),
                      item("FAILED", "失败", "dna.queryAudit.status.FAILED", 30),
                      item("REJECTED", "已拦截", "dna.queryAudit.status.REJECTED", 40))),
              new DictionaryDeclaration(
                  DnaDictionaryCodes.ASSET_TYPE,
                  "数据资产类型",
                  "DNA 逻辑数据资产的业务分类",
                  131,
                  List.of(
                      item("TABLE", "数据表", "dna.assetType.TABLE", 10),
                      item("VIEW", "视图", "dna.assetType.VIEW", 20),
                      item("SCHEMA", "模式空间", "dna.assetType.SCHEMA", 30),
                      item("DATASET", "数据集", "dna.assetType.DATASET", 40),
                      item("MODEL", "业务模型", "dna.assetType.MODEL", 50))),
              new DictionaryDeclaration(
                  DnaDictionaryCodes.CATALOG_TYPE,
                  "联邦目录类型",
                  "DNA 联邦查询目录的类型分类",
                  132,
                  List.of(
                      item("VIRTUAL", "虚拟目录", "dna.catalogType.VIRTUAL", 10),
                      item("DATA_SOURCE", "数据源直连目录", "dna.catalogType.DATA_SOURCE", 20)))));

  /** Public metadata constructor for module planning. */
  public DnaDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
