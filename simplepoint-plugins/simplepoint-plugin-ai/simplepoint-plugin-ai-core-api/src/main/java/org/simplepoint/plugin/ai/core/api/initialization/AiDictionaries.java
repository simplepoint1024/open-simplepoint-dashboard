package org.simplepoint.plugin.ai.core.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.ai.core.api.constants.AiDictionaryCodes;

/** Authoritative domain dictionary metadata for the AI core module. */
public final class AiDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "ai-core",
          "ai-core-domain-dictionaries",
          "1",
          360,
          List.of(
              new DictionaryDeclaration(
                  AiDictionaryCodes.SCOPE_TYPE,
                  "AI 资源作用域",
                  "AI 模型供给与调用台账的归属层级",
                  120,
                  List.of(
                      item("SYSTEM", "系统级", "ai.scope.SYSTEM", 10),
                      item("TENANT", "租户级", "ai.scope.TENANT", 20))),
              new DictionaryDeclaration(
                  AiDictionaryCodes.PROVIDER_TYPE,
                  "AI 协议提供商",
                  "AI 模型服务提供商协议类型",
                  121,
                  List.of(
                      item("OPENAI", "OpenAI", "ai.providerType.OPENAI", 10),
                      item("ANTHROPIC", "Anthropic", "ai.providerType.ANTHROPIC", 20),
                      item(
                          "OPENAI_COMPATIBLE",
                          "OpenAI 兼容接口",
                          "ai.providerType.OPENAI_COMPATIBLE",
                          30))),
              new DictionaryDeclaration(
                  AiDictionaryCodes.INVOCATION_OPERATION,
                  "AI 调用操作类型",
                  "AI 调用台账记录的推理操作分类",
                  122,
                  List.of(
                      item("GENERATION", "文本生成", "ai.operation.GENERATION", 10),
                      item("EMBEDDING", "向量嵌入", "ai.operation.EMBEDDING", 20),
                      item("RERANK", "结果重排", "ai.operation.RERANK", 30))),
              new DictionaryDeclaration(
                  AiDictionaryCodes.INVOCATION_STATUS,
                  "AI 调用状态",
                  "AI 模型调用的执行状态",
                  123,
                  List.of(
                      item("RUNNING", "执行中", "ai.invocationStatus.RUNNING", 10),
                      item("SUCCEEDED", "成功", "ai.invocationStatus.SUCCEEDED", 20),
                      item("FAILED", "失败", "ai.invocationStatus.FAILED", 30),
                      item("CANCELLED", "已取消", "ai.invocationStatus.CANCELLED", 40))),
              new DictionaryDeclaration(
                  AiDictionaryCodes.BILLING_STATUS,
                  "AI 计费状态",
                  "AI 调用台账记录的计费核算状态",
                  124,
                  List.of(
                      item("UNPRICED", "未定价", "ai.billingStatus.UNPRICED", 10),
                      item("PENDING", "待结算", "ai.billingStatus.PENDING", 20),
                      item("CALCULATED", "已计费", "ai.billingStatus.CALCULATED", 30),
                      item("NOT_CHARGED", "未扣费", "ai.billingStatus.NOT_CHARGED", 40)))));

  /** Public metadata constructor for module planning. */
  public AiDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
