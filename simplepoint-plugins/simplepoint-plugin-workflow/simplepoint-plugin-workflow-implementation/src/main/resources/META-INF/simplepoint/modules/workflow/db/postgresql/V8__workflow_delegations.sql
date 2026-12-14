-- Immutable workflow module schema, version 8: out-of-office approval delegations.
CREATE TABLE simpoint_workflow_delegations (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  delegator_id VARCHAR(64) NOT NULL,
  delegate_id VARCHAR(64) NOT NULL,
  definition_key VARCHAR(80),
  start_at TIMESTAMP WITH TIME ZONE NOT NULL,
  end_at TIMESTAMP WITH TIME ZONE NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  reason VARCHAR(500),
  created_by VARCHAR(64) NOT NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT ck_workflow_delegation_distinct_users CHECK (delegator_id <> delegate_id),
  CONSTRAINT ck_workflow_delegation_window CHECK (end_at > start_at)
);

CREATE INDEX idx_workflow_delegation_tenant_delegator
  ON simpoint_workflow_delegations (tenant_id, delegator_id, enabled, start_at, end_at);

CREATE INDEX idx_workflow_delegation_tenant_delegate
  ON simpoint_workflow_delegations (tenant_id, delegate_id, enabled);
