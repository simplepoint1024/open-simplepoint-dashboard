package org.simplepoint.plugin.infra.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.infra.api.constants.InfraDictionaryCodes;

/** Authoritative domain dictionaries for system infrastructure monitoring & middleware governance. */
public final class InfraDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "infra",
          "infra-domain-dictionaries",
          "1",
          360,
          List.of(
              new DictionaryDeclaration(
                  InfraDictionaryCodes.PROVIDER_CATEGORY,
                  "中间件能力分类",
                  "可拓展基础设施适配器的能力域分类",
                  120,
                  List.of(
                      item("MESSAGE_BROKER", "消息队列", "infra.category.MESSAGE_BROKER", 10),
                      item("SERVICE_REGISTRY", "注册中心", "infra.category.SERVICE_REGISTRY", 20),
                      item("CONFIG_CENTER", "配置中心", "infra.category.CONFIG_CENTER", 30))),
              new DictionaryDeclaration(
                  InfraDictionaryCodes.MQ_PROVIDER_TYPE,
                  "消息队列中间件类型",
                  "支持及预留拓展的消息代理类型",
                  121,
                  List.of(
                      item("RABBITMQ", "RabbitMQ", "infra.mqType.RABBITMQ", 10),
                      item("KAFKA", "Apache Kafka", "infra.mqType.KAFKA", 20),
                      item("ROCKETMQ", "Apache RocketMQ", "infra.mqType.ROCKETMQ", 30),
                      item("PULSAR", "Apache Pulsar", "infra.mqType.PULSAR", 40))),
              new DictionaryDeclaration(
                  InfraDictionaryCodes.REGISTRY_PROVIDER_TYPE,
                  "服务注册中心类型",
                  "支持及预留拓展的服务发现后端类型",
                  122,
                  List.of(
                      item("CONSUL", "HashiCorp Consul", "infra.registryType.CONSUL", 10),
                      item("LOCAL_STANDALONE", "本地单机实例", "infra.registryType.LOCAL_STANDALONE", 20),
                      item("NACOS", "Alibaba Nacos", "infra.registryType.NACOS", 30),
                      item("EUREKA", "Netflix Eureka", "infra.registryType.EUREKA", 40),
                      item("KUBERNETES", "Kubernetes Discovery", "infra.registryType.KUBERNETES", 50))),
              new DictionaryDeclaration(
                  InfraDictionaryCodes.CONFIG_PROVIDER_TYPE,
                  "配置中心类型",
                  "支持及预留拓展的配置中心后端类型",
                  123,
                  List.of(
                      item("CONSUL_KV", "Consul KV", "infra.configType.CONSUL_KV", 10),
                      item("LOCAL_PROFILE", "本地配置库", "infra.configType.LOCAL_PROFILE", 20),
                      item("NACOS", "Alibaba Nacos", "infra.configType.NACOS", 30),
                      item("APOLLO", "Ctrip Apollo", "infra.configType.APOLLO", 40),
                      item("SPRING_CLOUD_CONFIG", "Spring Cloud Config", "infra.configType.SPRING_CLOUD_CONFIG", 50))),
              new DictionaryDeclaration(
                  InfraDictionaryCodes.CONFIG_FORMAT,
                  "配置文件格式",
                  "配置中心条目的内容格式",
                  124,
                  List.of(
                      item("PROPERTIES", "Properties", "infra.configFormat.PROPERTIES", 10),
                      item("YAML", "YAML", "infra.configFormat.YAML", 20),
                      item("JSON", "JSON", "infra.configFormat.JSON", 30),
                      item("TEXT", "纯文本", "infra.configFormat.TEXT", 40))),
              new DictionaryDeclaration(
                  InfraDictionaryCodes.HEALTH_STATUS,
                  "健康状态",
                  "基础设施实例或中间件连接健康状态",
                  125,
                  List.of(
                      item("UP", "健康", "infra.health.UP", 10),
                      item("DEGRADED", "降级", "infra.health.DEGRADED", 20),
                      item("DOWN", "异常", "infra.health.DOWN", 30),
                      item("UNKNOWN", "未知", "infra.health.UNKNOWN", 40))),
              new DictionaryDeclaration(
                  InfraDictionaryCodes.EVENT_DIRECTION,
                  "平台事件方向",
                  "事务性事件台账的收发方向",
                  126,
                  List.of(
                      item("OUTBOX", "发件箱 (Outbox)", "infra.eventDirection.OUTBOX", 10),
                      item("INBOX", "收件箱 (Inbox)", "infra.eventDirection.INBOX", 20))),
              new DictionaryDeclaration(
                  InfraDictionaryCodes.EVENT_STATE,
                  "平台事件状态",
                  "事务性事件任务处理状态",
                  127,
                  List.of(
                      item("PENDING", "待处理", "infra.eventState.PENDING", 10),
                      item("PROCESSING", "处理中", "infra.eventState.PROCESSING", 20),
                      item("DONE", "已完成", "infra.eventState.DONE", 30),
                      item("DEAD", "死信", "infra.eventState.DEAD", 40))),
              new DictionaryDeclaration(
                  InfraDictionaryCodes.ROUTE_LAYER,
                  "服务路由层级",
                  "服务持有路由的三层视图分类",
                  128,
                  List.of(
                      item("RPC", "RPC 能力路由", "infra.routeLayer.RPC", 10),
                      item("HTTP", "HTTP 模块路由", "infra.routeLayer.HTTP", 20),
                      item("GATEWAY", "网关转发路由", "infra.routeLayer.GATEWAY", 30)))));

  /** Public metadata constructor for module planning. */
  public InfraDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
