CREATE INDEX idx_app_submission_actor_history
    ON simpoint_app_form_submissions (tenant_id, application_id, page_id, actor_id, created_at DESC, id DESC);

CREATE INDEX idx_app_submission_record_history
    ON simpoint_app_form_submissions (tenant_id, application_id, page_id, record_id, created_at DESC, id DESC);

CREATE INDEX idx_app_event_delivery_progress
    ON simpoint_app_form_event_deliveries (tenant_id, subscription_id, state) INCLUDE (confirmed_at);

CREATE INDEX idx_app_external_invocation_progress
    ON simpoint_app_external_form_inputs (tenant_id, page_id, client_id, state) INCLUDE (received_at);
