# SimplePoint Production Observability Stack

This directory contains ready-to-use Prometheus, Alertmanager, OpenTelemetry Collector, and Grafana configurations for both **microservices** and **standalone** SimplePoint deployments.

## Contents

| File | Purpose |
| --- | --- |
| `prometheus.yml` | Scrape configuration covering all SimplePoint services (`host`, `authorization`, `common`, `auditing`, `dna`, `ai`, `app`, `workflow`, `scheduler`, `mcp-gateway`), `standalone`, RabbitMQ (`:15692`), Consul (`:8500`), and OTel Collector (`:8888/:8889`). |
| `alert-rules.yml` | Alertmanager rules: `ServiceDown`, `HighHttp5xxRate`, `HighP99Latency`, `JvmHeapPressure`, `HikariPoolSaturation`, `ServiceRouterHighRpcErrorRate`, `RabbitMqDlqNonEmpty`, `OutboxDeadEvents`, and `OutboxPendingBacklogHigh`. |
| `grafana-simplepoint-overview.json` | Import-ready Grafana dashboard covering JVM heap/GC, HTTP RPS/error rate/P95/P99 latency, HikariCP pool saturation, ServiceRouter RPC latency, and RabbitMQ/Outbox queue depth. |
| `otel-collector-config.yaml` | OpenTelemetry Collector pipeline receiving OTLP gRPC (`:4317`) and HTTP (`:4318`) with memory limiting, batching, Jaeger/OTLP trace export, and Prometheus metrics export. |

## Quick Start

### 1. Prometheus & Alert Rules

Validate and start Prometheus with `prometheus.yml` and `alert-rules.yml` mounted in the same directory:

```bash
promtool check config deploy/observability/prometheus.yml
promtool check rules deploy/observability/alert-rules.yml
```

> **Security Note:** Never expose `/actuator/prometheus` or `/actuator/metrics` through public Ingress routes. Restrict scraping to cluster-internal networks or Kubernetes `NetworkPolicy` (see `deploy/helm/simplepoint/templates/servicemonitor.yaml`).

### 2. Opt-In OpenTelemetry Tracing

OTLP trace export is **disabled by default** in `simplepoint-boot-starter` so local development, unit tests, and collector-free environments never log connection-refused errors.

Enable OTLP trace export on any service by setting **either**:

```bash
OTEL_EXPORTER_OTLP_ENDPOINT=http://otel-collector:4318
# Optional: override sampling probability (default: 0.1)
MANAGEMENT_TRACING_SAMPLING_PROBABILITY=0.25
```

or explicitly:

```bash
SIMPLEPOINT_OTEL_ENABLED=true
OTEL_EXPORTER_OTLP_ENDPOINT=http://otel-collector:4318
```

To force-disable export even when an endpoint variable exists in the environment:

```bash
SIMPLEPOINT_OTEL_ENABLED=false
```

All Service Router HTTP calls automatically propagate W3C `traceparent` and `tracestate` headers (plus `X-Trace-Id` and `X-Request-Id` correlation headers) between consumer and provider services, binding them into SLF4J MDC (`traceId`, `spanId`, `requestId`).

### 3. RabbitMQ & Consul Metrics Prerequisites

- **RabbitMQ**: Enable the built-in Prometheus plugin (`rabbitmq-plugins enable rabbitmq_prometheus`) so port `15692` serves `/metrics`.
- **Consul**: Enable `telemetry.prometheus_retention_time` (for example `"60s"`) in Consul configuration so `/v1/agent/metrics?format=prometheus` returns time-series counters.

### 4. Import the Grafana Dashboard

1. Open Grafana -> **Dashboards** -> **New** -> **Import**.
2. Upload `deploy/observability/grafana-simplepoint-overview.json`.
3. Select your Prometheus datasource for `DS_PROMETHEUS` and click **Import**.
