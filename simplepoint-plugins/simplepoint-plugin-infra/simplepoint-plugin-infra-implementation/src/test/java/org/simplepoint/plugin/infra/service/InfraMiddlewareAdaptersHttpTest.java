package org.simplepoint.plugin.infra.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerMessageView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerOverviewView;
import org.simplepoint.plugin.infra.api.model.InfraModels.BrokerQueueView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigFormat;
import org.simplepoint.plugin.infra.api.model.InfraModels.HealthStatus;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderCategory;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.PublishBrokerMessageRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceMetricsView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceSummaryView;
import org.simplepoint.plugin.infra.api.spi.ConfigCenterProvider.RawConfigEntry;

/**
 * Local {@link HttpServer} integration tests exercising all 5 middleware SPI adapters (Nacos
 * Registry, Nacos Config, Apollo Config, Kafka Broker, RocketMQ Broker) end-to-end.
 */
class InfraMiddlewareAdaptersHttpTest {

  private final InfraHttpClientSupport httpSupport = new InfraHttpClientSupport();
  private HttpServer server;

  @AfterEach
  void tearDown() {
    if (server != null) {
      server.stop(0);
      server = null;
    }
  }

  @Test
  void nacosRegistryAdapterSupportsLoginDiscoveryMetricsAndErrorHandling() throws Exception {
    AtomicInteger loginCalls = new AtomicInteger();
    AtomicBoolean readiness404 = new AtomicBoolean(false);
    AtomicBoolean rejectAuth = new AtomicBoolean(false);
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = server.getAddress().getPort();

    server.createContext(
        "/nacos/v1/auth/login",
        ex -> {
          loginCalls.incrementAndGet();
          String body = readBody(ex);
          if (rejectAuth.get() || !body.contains("username=nacos")) {
            respond(ex, 403, "{\"error\":\"forbidden\"}");
            return;
          }
          respond(ex, 200, "{\"accessToken\":\"tok-nacos-123\",\"tokenTtl\":18000}");
        });
    server.createContext(
        "/nacos/v1/console/health/readiness",
        ex -> {
          if (readiness404.get()) {
            respond(ex, 404, "not found");
            return;
          }
          assertEquals("tok-nacos-123", ex.getRequestHeaders().getFirst("accessToken"));
          respond(ex, 200, "OK");
        });
    server.createContext(
        "/nacos/v1/ns/service/list",
        ex -> {
          assertTrue(ex.getRequestURI().getQuery().contains("accessToken=tok-nacos-123"));
          respond(ex, 200, "{\"count\":2,\"doms\":[\"order-service\",\"billing-service\"]}");
        });
    server.createContext(
        "/nacos/v1/ns/instance/list",
        ex -> {
          String q = ex.getRequestURI().getQuery();
          if (q.contains("serviceName=order-service")) {
            respond(
                ex,
                200,
                "{\"name\":\"order-service\",\"hosts\":["
                    + "{\"instanceId\":\"order-1\",\"ip\":\"127.0.0.1\",\"port\":"
                    + port
                    + ",\"healthy\":true,\"enabled\":true,\"clusterName\":\"DEFAULT\","
                    + "\"metadata\":{\"sp-router-capabilities\":\"order.api:1,order.read:1\"}},"
                    + "{\"instanceId\":\"order-2\",\"ip\":\"10.0.0.2\",\"port\":8081,"
                    + "\"healthy\":false,\"enabled\":true,\"clusterName\":\"ZONE_B\",\"metadata\":{}}"
                    + "]}");
          } else {
            respond(
                ex,
                200,
                "{\"name\":\"billing-service\",\"hosts\":["
                    + "{\"instanceId\":\"bill-1\",\"ip\":\"10.0.0.3\",\"port\":8082,"
                    + "\"healthy\":true,\"enabled\":true,\"clusterName\":\"DEFAULT\",\"metadata\":{}}"
                    + "]}");
          }
        });
    server.createContext(
        "/actuator/health", ex -> respond(ex, 200, "{\"status\":\"UP\",\"components\":{}}"));
    server.createContext(
        "/actuator/metrics/jvm.memory.used",
        ex -> respond(ex, 200, "{\"measurements\":[{\"value\":104857600}]}"));
    server.createContext(
        "/actuator/metrics/jvm.memory.max",
        ex -> respond(ex, 200, "{\"measurements\":[{\"value\":524288000}]}"));
    server.createContext(
        "/actuator/metrics/process.cpu.usage",
        ex -> respond(ex, 200, "{\"measurements\":[{\"value\":0.25}]}"));
    server.createContext(
        "/actuator/metrics/process.uptime",
        ex -> respond(ex, 200, "{\"measurements\":[{\"value\":3600}]}"));
    server.createContext(
        "/actuator/metrics/jvm.threads.live",
        ex -> respond(ex, 200, "{\"measurements\":[{\"value\":42}]}"));
    server.start();

    NacosRegistryAdapter adapter = new NacosRegistryAdapter(httpSupport);
    ProviderRuntimeConfig cfg =
        new ProviderRuntimeConfig(
            "id-1",
            "nacos-reg",
            "Nacos Registry",
            ProviderCategory.SERVICE_REGISTRY,
            "NACOS",
            "http://127.0.0.1:" + port,
            "nacos",
            "nacos-pass",
            "prod",
            Map.of("groupName", "APP_GROUP"));

    var health = adapter.testConnection(cfg);
    assertEquals(HealthStatus.UP, health.status());
    assertEquals(1, loginCalls.get());

    // Readiness 404 falls back cleanly to service list probe
    readiness404.set(true);
    assertEquals(HealthStatus.UP, adapter.testConnection(cfg).status());

    // Discovery + keyword filter + instance capability parsing
    List<ServiceSummaryView> all = adapter.listServices(cfg, null);
    assertEquals(2, all.size());
    ServiceSummaryView order =
        all.stream().filter(s -> "order-service".equals(s.serviceId())).findFirst().orElseThrow();
    assertEquals(HealthStatus.DEGRADED, order.healthStatus());
    assertEquals(1, order.healthyInstances());
    assertEquals(2, order.totalInstances());
    assertEquals(2, order.rpcCapabilityCount());

    List<ServiceSummaryView> filtered = adapter.listServices(cfg, "billing");
    assertEquals(1, filtered.size());
    assertEquals(HealthStatus.UP, filtered.get(0).healthStatus());

    // Actuator metrics probing on discovered instance
    ServiceInstanceView inst = order.instances().get(0);
    ServiceInstanceMetricsView metrics = adapter.probeInstanceMetrics(cfg, inst);
    assertEquals(HealthStatus.UP, metrics.healthStatus());
    assertEquals(100.0, metrics.jvmMemoryUsedMb());
    assertEquals(42, metrics.liveThreads());

    // Auth failure degrades gracefully
    rejectAuth.set(true);
    assertEquals(HealthStatus.DOWN, adapter.testConnection(cfg).status());
    assertTrue(adapter.listServices(cfg, null).isEmpty());

    // SSRF cloud metadata endpoint blocked
    ProviderRuntimeConfig ssrfCfg =
        new ProviderRuntimeConfig(
            "id-ssrf",
            "nacos-ssrf",
            "SSRF",
            ProviderCategory.SERVICE_REGISTRY,
            "NACOS",
            "http://169.254.169.254",
            null,
            null,
            null,
            Map.of());
    assertEquals(HealthStatus.UNKNOWN, adapter.testConnection(ssrfCfg).status());
  }

  @Test
  void nacosConfigAdapterSupportsListGetPublishDeleteAndErrorMapping() throws Exception {
    Map<String, String> store = new ConcurrentHashMap<>();
    store.put("prod/APP_GROUP/app.yaml", "server:\n  port: 8080\n");
    AtomicBoolean failWrites = new AtomicBoolean(false);
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = server.getAddress().getPort();

    server.createContext(
        "/nacos/v1/console/health/readiness",
        ex -> {
          assertEquals("direct-token-99", ex.getRequestHeaders().getFirst("accessToken"));
          respond(ex, 200, "OK");
        });
    server.createContext(
        "/nacos/v1/cs/configs",
        ex -> {
          String method = ex.getRequestMethod();
          String query = ex.getRequestURI().getQuery() == null ? "" : ex.getRequestURI().getQuery();
          if ("GET".equals(method) && query.contains("search=accurate")) {
            StringBuilder items = new StringBuilder("[");
            boolean first = true;
            for (var entry : store.entrySet()) {
              String[] parts = entry.getKey().split("/", 3);
              if (!first) {
                items.append(',');
              }
              first = false;
              items
                  .append("{\"tenant\":\"")
                  .append(parts[0])
                  .append("\",\"group\":\"")
                  .append(parts[1])
                  .append("\",\"dataId\":\"")
                  .append(parts[2])
                  .append("\",\"type\":\"yaml\",\"content\":\"")
                  .append(entry.getValue().replace("\n", "\\n"))
                  .append("\"}");
            }
            items.append(']');
            respond(ex, 200, "{\"totalCount\":" + store.size() + ",\"pageItems\":" + items + "}");
          } else if ("GET".equals(method)) {
            Map<String, String> q = parseForm(query);
            String key = q.getOrDefault("tenant", "public") + "/" + q.get("group") + "/" + q.get("dataId");
            String val = store.get(key);
            if (val == null) {
              respond(ex, 404, "config data not exist");
            } else {
              respond(ex, 200, val);
            }
          } else if ("POST".equals(method)) {
            if (failWrites.get()) {
              respond(ex, 500, "false");
              return;
            }
            Map<String, String> form = parseForm(readBody(ex));
            String key =
                form.getOrDefault("tenant", "public")
                    + "/"
                    + form.get("group")
                    + "/"
                    + form.get("dataId");
            store.put(key, form.getOrDefault("content", ""));
            respond(ex, 200, "true");
          } else if ("DELETE".equals(method)) {
            if (failWrites.get()) {
              respond(ex, 200, "false");
              return;
            }
            Map<String, String> q = parseForm(query);
            String key = q.getOrDefault("tenant", "public") + "/" + q.get("group") + "/" + q.get("dataId");
            store.remove(key);
            respond(ex, 200, "true");
          }
        });
    server.start();

    NacosConfigAdapter adapter = new NacosConfigAdapter(httpSupport);
    ProviderRuntimeConfig cfg =
        new ProviderRuntimeConfig(
            "id-2",
            "nacos-cfg",
            "Nacos Config",
            ProviderCategory.CONFIG_CENTER,
            "NACOS",
            "http://127.0.0.1:" + port + "/nacos",
            null,
            "direct-token-99",
            "prod",
            Map.of());

    assertEquals(HealthStatus.UP, adapter.testConnection(cfg).status());

    List<RawConfigEntry> entries = adapter.listEntries(cfg, "prod", "APP_GROUP", "app");
    assertEquals(1, entries.size());
    assertEquals(ConfigFormat.YAML, entries.get(0).format());

    adapter.putEntry(cfg, "prod", "APP_GROUP", "feature.json", ConfigFormat.JSON, "{\"v\":2}");
    RawConfigEntry loaded = adapter.getEntry(cfg, "prod", "APP_GROUP", "feature.json").orElseThrow();
    assertEquals("{\"v\":2}", loaded.content());
    assertEquals(ConfigFormat.JSON, loaded.format());

    assertTrue(adapter.deleteEntry(cfg, "prod", "APP_GROUP", "feature.json"));
    assertTrue(adapter.getEntry(cfg, "prod", "APP_GROUP", "feature.json").isEmpty());
    assertTrue(adapter.triggerRefresh(cfg, "order-service").accepted());

    failWrites.set(true);
    InfraException writeErr =
        assertThrows(
            InfraException.class,
            () -> adapter.putEntry(cfg, "prod", "APP_GROUP", "bad.yaml", ConfigFormat.YAML, "a: 1"));
    assertEquals(502, writeErr.httpStatus());
    assertEquals("INFRA_CONFIG_WRITE_FAILED", writeErr.code());

    InfraException delErr =
        assertThrows(
            InfraException.class,
            () -> adapter.deleteEntry(cfg, "prod", "APP_GROUP", "app.yaml"));
    assertEquals("INFRA_CONFIG_DELETE_FAILED", delErr.code());
  }

  @Test
  void apolloConfigAdapterSupportsTokenAuthListGetUpsertReleaseAndDelete() throws Exception {
    Map<String, String> items = new ConcurrentHashMap<>();
    items.put("timeout.ms", "3000");
    AtomicInteger releaseCalls = new AtomicInteger();
    AtomicBoolean failRelease = new AtomicBoolean(false);
    AtomicReference<String> lastAuthHeader = new AtomicReference<>();

    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = server.getAddress().getPort();

    String nsPrefix = "/openapi/v1/envs/PRO/apps/billing-app/clusters/default/namespaces/application";
    server.createContext(
        nsPrefix,
        ex -> {
          String auth = ex.getRequestHeaders().getFirst("Authorization");
          lastAuthHeader.set(auth);
          if (!"apollo-open-token-xyz".equals(auth)) {
            respond(ex, 401, "{\"message\":\"unauthorized\"}");
            return;
          }
          String path = ex.getRequestURI().getPath();
          String method = ex.getRequestMethod();
          if (path.equals(nsPrefix) && "GET".equals(method)) {
            StringBuilder arr = new StringBuilder("[");
            boolean first = true;
            for (var e : items.entrySet()) {
              if (!first) {
                arr.append(',');
              }
              first = false;
              arr.append("{\"key\":\"").append(e.getKey()).append("\",\"value\":\"").append(e.getValue()).append("\"}");
            }
            arr.append(']');
            respond(
                ex,
                200,
                "{\"appId\":\"billing-app\",\"clusterName\":\"default\",\"namespaceName\":\"application\","
                    + "\"format\":\"properties\",\"items\":"
                    + arr
                    + "}");
          } else if (path.equals(nsPrefix + "/releases") && "POST".equals(method)) {
            releaseCalls.incrementAndGet();
            if (failRelease.get()) {
              respond(ex, 500, "{\"message\":\"release failed\"}");
            } else {
              respond(ex, 200, "{\"id\":101,\"name\":\"release-1\"}");
            }
          } else if (path.startsWith(nsPrefix + "/items/")) {
            String key = path.substring((nsPrefix + "/items/").length());
            if ("GET".equals(method)) {
              String val = items.get(key);
              if (val == null) {
                respond(ex, 404, "{}");
              } else {
                respond(ex, 200, "{\"key\":\"" + key + "\",\"value\":\"" + val + "\"}");
              }
            } else if ("PUT".equals(method)) {
              String body = readBody(ex);
              int valueStart = body.indexOf("\"value\":\"");
              int valueEnd = body.indexOf("\"", valueStart + 9);
              String val =
                  valueStart >= 0 && valueEnd > valueStart
                      ? body.substring(valueStart + 9, valueEnd)
                      : "";
              items.put(key, val);
              respond(ex, 200, "{\"key\":\"" + key + "\",\"value\":\"" + val + "\"}");
            } else if ("DELETE".equals(method)) {
              assertTrue(ex.getRequestURI().getQuery().contains("operator=ops-user"));
              items.remove(key);
              respond(ex, 200, "");
            }
          } else {
            respond(ex, 404, "{}");
          }
        });
    server.start();

    ApolloConfigAdapter adapter = new ApolloConfigAdapter(httpSupport);
    ProviderRuntimeConfig cfg =
        new ProviderRuntimeConfig(
            "id-3",
            "apollo-prod",
            "Apollo Prod",
            ProviderCategory.CONFIG_CENTER,
            "APOLLO",
            "http://127.0.0.1:" + port,
            "ops-user",
            "apollo-open-token-xyz",
            "billing-app",
            Map.of("env", "PRO", "cluster", "default", "namespace", "application"));

    assertEquals(HealthStatus.UP, adapter.testConnection(cfg).status());
    assertEquals("apollo-open-token-xyz", lastAuthHeader.get());

    List<RawConfigEntry> list = adapter.listEntries(cfg, "application", "default", "timeout");
    assertEquals(1, list.size());
    assertEquals("3000", list.get(0).content());

    adapter.putEntry(cfg, "application", "default", "retry.max", ConfigFormat.PROPERTIES, "5");
    assertEquals(1, releaseCalls.get());
    assertEquals("5", adapter.getEntry(cfg, "application", "default", "retry.max").orElseThrow().content());

    assertTrue(adapter.triggerRefresh(cfg, "billing-app").accepted());
    assertEquals(2, releaseCalls.get());

    assertTrue(adapter.deleteEntry(cfg, "application", "default", "retry.max"));
    assertTrue(adapter.getEntry(cfg, "application", "default", "retry.max").isEmpty());

    failRelease.set(true);
    InfraException relErr =
        assertThrows(
            InfraException.class,
            () -> adapter.putEntry(cfg, "application", "default", "k", ConfigFormat.PROPERTIES, "1"));
    assertEquals("INFRA_CONFIG_RELEASE_FAILED", relErr.code());
    assertFalse(adapter.triggerRefresh(cfg, null).accepted());

    // Wrong token -> DOWN
    ProviderRuntimeConfig badAuth =
        new ProviderRuntimeConfig(
            "id-3b",
            "apollo-bad",
            "Apollo Bad",
            ProviderCategory.CONFIG_CENTER,
            "APOLLO",
            "http://127.0.0.1:" + port,
            "ops-user",
            "wrong-token",
            "billing-app",
            Map.of("env", "PRO"));
    assertEquals(HealthStatus.DOWN, adapter.testConnection(badAuth).status());
  }

  @Test
  void kafkaBrokerAdapterSupportsOverviewTopicsLagPeekPublishAndErrorHandling() throws Exception {
    AtomicReference<String> lastPublished = new AtomicReference<>();
    AtomicBoolean failPublish = new AtomicBoolean(false);
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = server.getAddress().getPort();

    server.createContext(
        "/v3/clusters",
        ex -> {
          String path = ex.getRequestURI().getPath();
          if ("/v3/clusters".equals(path)) {
            respond(
                ex,
                200,
                "{\"data\":[{\"cluster_id\":\"lkc-prod-1\",\"cluster_name\":\"prod-kafka\",\"kafka_version\":\"3.7\"}]}");
          } else if ("/v3/clusters/lkc-prod-1/brokers".equals(path)) {
            respond(ex, 200, "{\"data\":[{\"broker_id\":1},{\"broker_id\":2},{\"broker_id\":3}]}");
          } else if ("/v3/clusters/lkc-prod-1/topics".equals(path)) {
            respond(
                ex,
                200,
                "{\"data\":["
                    + "{\"topic_name\":\"orders.events\",\"partitions_count\":6,\"replication_factor\":3,\"is_internal\":false},"
                    + "{\"topic_name\":\"orders.events.dlq\",\"partitions_count\":2,\"replication_factor\":3,\"is_internal\":false}"
                    + "]}");
          } else if ("/v3/clusters/lkc-prod-1/consumer-groups".equals(path)) {
            respond(
                ex,
                200,
                "{\"data\":[{\"consumer_group_id\":\"order-worker\",\"state\":\"STABLE\"}]}");
          } else if ("/v3/clusters/lkc-prod-1/consumer-groups/order-worker/lags".equals(path)) {
            respond(
                ex,
                200,
                "{\"data\":["
                    + "{\"topic_name\":\"orders.events\",\"partition_id\":0,\"lag\":120},"
                    + "{\"topic_name\":\"orders.events\",\"partition_id\":1,\"lag\":30},"
                    + "{\"topic_name\":\"orders.events.dlq\",\"partition_id\":0,\"lag\":4}"
                    + "]}");
          } else {
            respond(ex, 404, "{}");
          }
        });
    server.createContext(
        "/topics/orders.events",
        ex -> {
          String path = ex.getRequestURI().getPath();
          if (path.endsWith("/messages") && "GET".equals(ex.getRequestMethod())) {
            respond(
                ex,
                200,
                "{\"data\":[{\"topic\":\"orders.events\",\"partition\":0,\"offset\":501,"
                    + "\"key\":\"ord-100\",\"value\":{\"amount\":99}}]}");
          } else if ("POST".equals(ex.getRequestMethod())) {
            lastPublished.set(readBody(ex));
            if (failPublish.get()) {
              respond(ex, 200, "{\"offsets\":[{\"error_code\":50001,\"error\":\"broker error\"}]}");
            } else {
              respond(ex, 200, "{\"offsets\":[{\"partition\":0,\"offset\":502}]}");
            }
          } else {
            respond(ex, 404, "{}");
          }
        });
    server.start();

    KafkaBrokerAdapter adapter = new KafkaBrokerAdapter(httpSupport);
    ProviderRuntimeConfig cfg =
        new ProviderRuntimeConfig(
            "id-4",
            "kafka-prod",
            "Kafka Prod",
            ProviderCategory.MESSAGE_BROKER,
            "KAFKA",
            "http://127.0.0.1:" + port,
            null,
            "kafka-bearer-token",
            null,
            Map.of());

    assertEquals(HealthStatus.UP, adapter.testConnection(cfg).status());

    BrokerOverviewView overview = adapter.getOverview(cfg);
    assertEquals(HealthStatus.UP, overview.status());
    assertEquals("prod-kafka", overview.clusterName());
    assertEquals(3, overview.nodeCount());
    assertEquals(2, overview.queueCount());
    assertEquals(1, overview.consumerCount());
    assertEquals(154L, overview.messagesReady());

    List<BrokerQueueView> queues = adapter.listQueues(cfg, null, null);
    assertEquals(2, queues.size());
    BrokerQueueView orders =
        queues.stream().filter(q -> "orders.events".equals(q.name())).findFirst().orElseThrow();
    assertEquals(150L, orders.messagesReady());
    assertEquals(1, orders.consumers());
    BrokerQueueView dlq =
        queues.stream().filter(q -> "orders.events.dlq".equals(q.name())).findFirst().orElseThrow();
    assertEquals("dlq", dlq.queueType());
    assertEquals(4L, dlq.messagesReady());

    assertEquals(2, adapter.listExchanges(cfg, null, null).size());
    assertEquals(2, adapter.listBindings(cfg, null, "order-worker").size());

    List<BrokerMessageView> peeked = adapter.peekMessages(cfg, null, "orders.events", 5);
    assertEquals(1, peeked.size());
    assertEquals("ord-100", peeked.get(0).routingKey());
    assertEquals(501L, peeked.get(0).properties().get("offset"));

    assertTrue(
        adapter.publishMessage(
            cfg,
            new PublishBrokerMessageRequest(
                "kafka-prod", null, "orders.events", "ord-200", "{\"ok\":true}", "application/json", "test")));
    assertNotNull(lastPublished.get());
    assertTrue(lastPublished.get().contains("ord-200"));

    failPublish.set(true);
    InfraException pubErr =
        assertThrows(
            InfraException.class,
            () ->
                adapter.publishMessage(
                    cfg,
                    new PublishBrokerMessageRequest(
                        "kafka-prod", null, "orders.events", "k", "v", null, "test")));
    assertEquals("INFRA_MQ_PUBLISH_FAILED", pubErr.code());

    InfraException purgeErr =
        assertThrows(InfraException.class, () -> adapter.purgeQueue(cfg, null, "orders.events"));
    assertEquals(501, purgeErr.httpStatus());
  }

  @Test
  void rocketMqBrokerAdapterSupportsOverviewDlqStatsPeekPublishAndErrorHandling() throws Exception {
    final AtomicReference<String> sentPayload = new AtomicReference<>();
    AtomicBoolean failCluster = new AtomicBoolean(false);
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = server.getAddress().getPort();

    server.createContext(
        "/cluster/list.query",
        ex -> {
          if (failCluster.get()) {
            respond(ex, 200, "{\"status\":-1,\"errMsg\":\"namesrv offline\"}");
            return;
          }
          respond(
              ex,
              200,
              "{\"status\":0,\"data\":{"
                  + "\"clusterInfo\":{\"clusterAddrTable\":{\"DefaultCluster\":[\"broker-a\"]}},"
                  + "\"brokerServer\":{\"broker-a\":{\"0\":{"
                  + "\"brokerVersionDesc\":\"V5_2_0\",\"putTps\":\"18.5 15.0\",\"getTransferedTps\":\"17.0 14.0\"}}}}}");
        });
    server.createContext(
        "/topic/list.query",
        ex ->
            respond(
                ex,
                200,
                "{\"status\":0,\"data\":{\"topicList\":[\"PAY_EVENTS\",\"%DLQ%pay-consumer\"]}}"));
    server.createContext(
        "/consumer/groupList.query",
        ex ->
            respond(
                ex,
                200,
                "{\"status\":0,\"data\":[{\"group\":\"pay-consumer\",\"count\":4,\"diffTotal\":25,\"topic\":\"PAY_EVENTS\"}]}"));
    server.createContext(
        "/topic/stats.query",
        ex ->
            respond(
                ex,
                200,
                "{\"status\":0,\"data\":{\"offsetTable\":{"
                    + "\"q0\":{\"minOffset\":0,\"maxOffset\":7},"
                    + "\"q1\":{\"minOffset\":2,\"maxOffset\":5}}}}"));
    server.createContext(
        "/message/queryMessageByTopic.query",
        ex ->
            respond(
                ex,
                200,
                "{\"status\":0,\"data\":[{\"topic\":\"PAY_EVENTS\",\"msgId\":\"rmq-msg-1\","
                    + "\"tags\":\"PAID\",\"keys\":\"pay-9\",\"messageBody\":\"{\\\"paid\\\":true}\","
                    + "\"queueId\":1,\"queueOffset\":44,\"reconsumeTimes\":1}]}"));
    server.createContext(
        "/topic/sendTopicMessage.do",
        ex -> {
          sentPayload.set(readBody(ex));
          respond(ex, 200, "{\"status\":0,\"data\":{\"sendStatus\":\"SEND_OK\",\"msgId\":\"m-2\"}}");
        });
    server.start();

    RocketMqBrokerAdapter adapter = new RocketMqBrokerAdapter(httpSupport);
    ProviderRuntimeConfig cfg =
        new ProviderRuntimeConfig(
            "id-5",
            "rmq-prod",
            "RocketMQ Prod",
            ProviderCategory.MESSAGE_BROKER,
            "ROCKETMQ",
            "http://127.0.0.1:" + port,
            "admin",
            "secret",
            "DefaultCluster",
            Map.of());

    assertEquals(HealthStatus.UP, adapter.testConnection(cfg).status());

    BrokerOverviewView overview = adapter.getOverview(cfg);
    assertEquals(HealthStatus.UP, overview.status());
    assertEquals("DefaultCluster", overview.clusterName());
    assertEquals("V5_2_0", overview.version());
    assertEquals(1, overview.nodeCount());
    assertEquals(2, overview.queueCount());
    assertEquals(4, overview.consumerCount());
    assertEquals(25L, overview.messagesReady());
    assertEquals(18.5, overview.publishRatePerSec());

    List<BrokerQueueView> queues = adapter.listQueues(cfg, null, null);
    assertEquals(2, queues.size());
    BrokerQueueView dlq =
        queues.stream().filter(q -> "%DLQ%pay-consumer".equals(q.name())).findFirst().orElseThrow();
    assertEquals("dlq", dlq.queueType());
    assertEquals(10L, dlq.messagesReady()); // (7-0) + (5-2) = 10

    List<BrokerMessageView> msgs = adapter.peekMessages(cfg, null, "PAY_EVENTS", 5);
    assertEquals(1, msgs.size());
    assertEquals("PAID", msgs.get(0).routingKey());
    assertTrue(msgs.get(0).redelivered());
    assertEquals("rmq-msg-1", msgs.get(0).properties().get("msgId"));

    assertTrue(
        adapter.publishMessage(
            cfg,
            new PublishBrokerMessageRequest(
                "rmq-prod", null, "PAY_EVENTS", "REFUND", "{\"id\":9}", "application/json", "ops")));
    assertTrue(sentPayload.get().contains("\"topic\":\"PAY_EVENTS\""));
    assertTrue(sentPayload.get().contains("\"tag\":\"REFUND\""));

    assertThrows(InfraException.class, () -> adapter.purgeQueue(cfg, null, "PAY_EVENTS"));

    failCluster.set(true);
    assertEquals(HealthStatus.DOWN, adapter.testConnection(cfg).status());
    assertEquals(HealthStatus.DEGRADED, adapter.getOverview(cfg).status());
  }

  private static String readBody(final HttpExchange ex) throws IOException {
    return new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
  }

  private static void respond(final HttpExchange ex, final int status, final String body)
      throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
    ex.sendResponseHeaders(status, bytes.length);
    ex.getResponseBody().write(bytes);
    ex.close();
  }

  private static Map<String, String> parseForm(final String raw) {
    Map<String, String> out = new java.util.LinkedHashMap<>();
    if (raw == null || raw.isBlank()) {
      return out;
    }
    for (String pair : raw.split("&")) {
      int idx = pair.indexOf('=');
      if (idx > 0) {
        String k = java.net.URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
        String v = java.net.URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
        out.put(k, v);
      }
    }
    return out;
  }
}
