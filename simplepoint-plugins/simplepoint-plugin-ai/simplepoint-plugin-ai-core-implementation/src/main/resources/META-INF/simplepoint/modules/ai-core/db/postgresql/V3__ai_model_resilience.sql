-- PostgreSQL migration v3 for ai-core: model fallback chain, circuit-breaker settings, and invocation fallback audit.
-- Compatible with H2 PostgreSQL mode.

ALTER TABLE simpoint_ai_models ADD COLUMN IF NOT EXISTS fallback_model_ids_json text;
ALTER TABLE simpoint_ai_models ADD COLUMN IF NOT EXISTS circuit_error_threshold integer;
ALTER TABLE simpoint_ai_models ADD COLUMN IF NOT EXISTS circuit_open_seconds integer;
ALTER TABLE simpoint_ai_models ADD COLUMN IF NOT EXISTS latency_threshold_ms integer;

ALTER TABLE simpoint_ai_invocations ADD COLUMN IF NOT EXISTS fallback_used boolean;
ALTER TABLE simpoint_ai_invocations ADD COLUMN IF NOT EXISTS requested_model_definition_id character varying(64);
