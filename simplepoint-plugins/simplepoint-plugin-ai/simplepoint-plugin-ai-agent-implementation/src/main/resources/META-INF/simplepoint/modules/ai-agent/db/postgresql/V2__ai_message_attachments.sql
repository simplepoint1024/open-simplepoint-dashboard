-- PostgreSQL migration v2 for ai-agent: lightweight multimodal attachment metadata on conversation messages.
-- Compatible with H2 PostgreSQL mode.

ALTER TABLE simpoint_ai_conversation_messages ADD COLUMN IF NOT EXISTS attachments_json text;
