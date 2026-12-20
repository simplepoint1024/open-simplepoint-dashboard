package org.simplepoint.plugin.i18n.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.i18n.api.constants.I18nDictionaryCodes;

/** Authoritative domain dictionary metadata for the internationalization module. */
public final class I18nDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "i18n",
          "i18n-domain-dictionaries",
          "1",
          395,
          List.of(
              new DictionaryDeclaration(
                  I18nDictionaryCodes.REGION_LEVEL,
                  "行政区域层级",
                  "国际化地理区域的行政层级分类",
                  160,
                  List.of(
                      item("country", "国家/地区", "i18n.regionLevel.country", 10),
                      item("province", "省/直辖市/州", "i18n.regionLevel.province", 20),
                      item("city", "市", "i18n.regionLevel.city", 30),
                      item("district", "区/县", "i18n.regionLevel.district", 40),
                      item("street", "街道/乡镇", "i18n.regionLevel.street", 50))),
              new DictionaryDeclaration(
                  I18nDictionaryCodes.LANGUAGE_DIRECTION,
                  "文字排版方向",
                  "语言界面的文字阅读与排版方向",
                  161,
                  List.of(
                      item("LTR", "从左到右 (LTR)", "i18n.textDirection.LTR", 10),
                      item("RTL", "从右到左 (RTL)", "i18n.textDirection.RTL", 20)))));

  /** Public metadata constructor for module planning. */
  public I18nDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
