import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {setStoredContextId, setStoredTenantId} from '../api/contextId';
import {workflowApi} from './api';

type RecordedCall = {
  url: string;
  method: string;
  body?: string;
  signal?: AbortSignal | null;
};

describe('workflowApi', () => {
  const originalFetch = globalThis.fetch;
  let calls: RecordedCall[] = [];
  const lastCall = () => calls[calls.length - 1];

  beforeEach(() => {
    localStorage.clear();
    setStoredTenantId('tenant-1');
    setStoredContextId('ctx-1', 'tenant-1');
    calls = [];

    globalThis.fetch = vi.fn<typeof fetch>().mockImplementation(async (input, init) => {
      const url = String(input);
      if (url === '/csrf') {
        return new Response(
          JSON.stringify({token: 'wf-csrf', headerName: 'X-CSRF-TOKEN', parameterName: '_csrf'}),
          {status: 200, headers: {'content-type': 'application/json'}},
        );
      }
      calls.push({
        url,
        method: init?.method ?? 'GET',
        body: typeof init?.body === 'string' ? init.body : undefined,
        signal: init?.signal,
      });

      if (url.startsWith('/workflow/definitions/literal-preview')) {
        return new Response(JSON.stringify({value: '42.5'}), {
          status: 200,
          headers: {'content-type': 'application/json'},
        });
      }
      return new Response(JSON.stringify({ok: true}), {
        status: 200,
        headers: {'content-type': 'application/json'},
      });
    });
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('calls history removal, inbox, and preview endpoints with proper encoding and unwrapping', async () => {
    const controller = new AbortController();

    await workflowApi.historyRemovalCapability(controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/instances/history-removals/capability',
      method: 'GET',
      signal: controller.signal,
    });

    await workflowApi.requestHistoryRemoval('batch-1', [{id: 'i1', endedAt: '2026-01-01T00:00:00Z'}], controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/instances/history-removals',
      method: 'POST',
      body: JSON.stringify({id: 'batch-1', instances: [{id: 'i1', endedAt: '2026-01-01T00:00:00Z'}]}),
    });

    await workflowApi.historyRemovalProgress('batch/1?x=1', controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/instances/history-removals/batch%2F1%3Fx%3D1',
      method: 'GET',
    });

    await workflowApi.inboxItem('task/1', controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/inbox/tasks/task%2F1',
      method: 'GET',
    });

    await workflowApi.priorityLiteralPreview('50', controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/definitions/priority-preview?value=50',
      method: 'GET',
    });

    const literal = await workflowApi.numericLiteralPreview('1 + 2', controller.signal);
    expect(literal).toBe('42.5');
    expect(lastCall()).toMatchObject({
      url: '/workflow/definitions/literal-preview?expression=1+%2B+2',
      method: 'GET',
    });
  });

  it('calls definition lifecycle, draft, version, and publishing endpoints accurately', async () => {
    const controller = new AbortController();
    const formContract = {version: 1, fields: []} as unknown as Parameters<typeof workflowApi.saveDraft>[1]['formContract'];

    await workflowApi.definitions('leave', 1, 50, controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/definitions?keyword=leave&page=1&size=50', method: 'GET'});

    await workflowApi.permissions(controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/definitions/permissions', method: 'GET'});

    await workflowApi.runtimePermissions(controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/runtime/permissions', method: 'GET'});

    await workflowApi.createDefinition({key: 'leave', name: 'Leave', category: 'HR'}, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/definitions',
      method: 'POST',
      body: JSON.stringify({key: 'leave', name: 'Leave', category: 'HR'}),
    });

    await workflowApi.definition('def-1', controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/definitions/def-1', method: 'GET'});

    await workflowApi.deleteDefinitions([{id: 'def-1', expectedRevision: 3}], controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/definitions',
      method: 'DELETE',
      body: JSON.stringify([{id: 'def-1', expectedRevision: 3}]),
    });

    await workflowApi.offlineDefinition('def/1', 2, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/definitions/def%2F1/offline?expectedVersion=2',
      method: 'PUT',
    });

    await workflowApi.version('def-1', 2, controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/definitions/def-1/versions/2', method: 'GET'});

    await workflowApi.saveDraft(
      'def-1',
      {expectedRevision: 1, name: 'Leave', bpmnXml: '<xml/>', formContract},
      controller.signal,
    );
    expect(lastCall()).toMatchObject({
      url: '/workflow/definitions/def-1/draft',
      method: 'PUT',
      body: JSON.stringify({expectedRevision: 1, name: 'Leave', bpmnXml: '<xml/>', formContract}),
    });

    await workflowApi.publish('def-1', 2, 'Initial release', controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/definitions/def-1/publish',
      method: 'POST',
      body: JSON.stringify({expectedRevision: 2, comment: 'Initial release'}),
    });

    await workflowApi.copyVersion('def-1', 2, 3, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/definitions/def-1/versions/2/copy-to-draft?expectedRevision=3',
      method: 'POST',
      body: '{}',
    });
  });

  it('calls runtime instance, task, audit, form, and action endpoints with default/custom idempotency keys', async () => {
    const controller = new AbortController();

    await workflowApi.start('def-1', {title: 'Trip', version: 2, ccUserIds: ['u2']}, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/definitions/def-1/instances',
      method: 'POST',
      body: JSON.stringify({title: 'Trip', version: 2, ccUserIds: ['u2']}),
    });

    await workflowApi.resubmissionForm('inst/1', controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/instances/inst%2F1/resubmission-form', method: 'GET'});

    await workflowApi.resubmit('inst/1', {title: 'Retry'}, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/instances/inst%2F1/resubmit',
      method: 'POST',
      body: JSON.stringify({title: 'Retry', idempotencyKey: 'resubmit:inst/1'}),
    });

    await workflowApi.resubmit('inst/1', {title: 'Retry2', idempotencyKey: 'custom-r'}, controller.signal);
    expect(lastCall()?.body).toBe(JSON.stringify({title: 'Retry2', idempotencyKey: 'custom-r'}));

    await workflowApi.actions('inst/1', 2, controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/instances/inst%2F1/actions?page=2&size=20', method: 'GET'});

    await workflowApi.startForm('def-1', 3, controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/definitions/def-1/start-form?version=3', method: 'GET'});

    await workflowApi.taskForm('task-1', controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/tasks/task-1/form', method: 'GET'});

    await workflowApi.pendingTasks('k', 0, 50, controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/tasks/pending?keyword=k&page=0&size=50', method: 'GET'});

    await workflowApi.completedTasks('k', 1, 50, controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/tasks/completed?keyword=k&page=1&size=50', method: 'GET'});

    await workflowApi.claim('task-1', controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/tasks/task-1/claim', method: 'POST', body: '{}'});

    await workflowApi.complete('task-1', {comment: 'ok'}, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/tasks/task-1/complete',
      method: 'POST',
      body: JSON.stringify({comment: 'ok', idempotencyKey: 'complete:task-1'}),
    });

    await workflowApi.complete('task-1', {comment: 'ok', idempotencyKey: 'custom-c'}, controller.signal);
    expect(lastCall()?.body).toBe(JSON.stringify({comment: 'ok', idempotencyKey: 'custom-c'}));

    await workflowApi.startedInstances('a', 0, 50, controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/instances/started?keyword=a&page=0&size=50', method: 'GET'});

    await workflowApi.copiedInstances('b', 0, 50, controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/instances/copied?keyword=b&page=0&size=50', method: 'GET'});

    await workflowApi.instances('c', 'RUNNING', 0, 50, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/instances?keyword=c&status=RUNNING&page=0&size=50',
      method: 'GET',
    });

    await workflowApi.diagram('inst-1', controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/instances/inst-1/diagram', method: 'GET'});

    await workflowApi.progress('inst/1', controller.signal);
    expect(lastCall()).toMatchObject({url: '/workflow/instances/inst%2F1/progress', method: 'GET'});

    await workflowApi.nodeHistory('inst/1', 'node/A', 1, true, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/instances/inst%2F1/nodes/node%2FA?page=1&size=20&activeOnly=true',
      method: 'GET',
    });

    await workflowApi.cancel('inst-1', 'No longer needed', controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/instances/inst-1/cancel',
      method: 'POST',
      body: JSON.stringify({reason: 'No longer needed', idempotencyKey: 'cancel:inst-1'}),
    });

    await workflowApi.reject('task/1', 'Incomplete', controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/tasks/task%2F1/reject',
      method: 'POST',
      body: JSON.stringify({reason: 'Incomplete', idempotencyKey: 'reject:task/1'}),
    });

    await workflowApi.withdraw('inst/1', 'Mistake', controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/instances/inst%2F1/withdraw',
      method: 'POST',
      body: JSON.stringify({reason: 'Mistake', idempotencyKey: 'withdraw:inst/1'}),
    });

    await workflowApi.transfer('task/1', {targetUserId: 'u2', reason: 'OOO'}, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/tasks/task%2F1/transfer',
      method: 'POST',
      body: JSON.stringify({targetUserId: 'u2', reason: 'OOO'}),
    });

    await workflowApi.delegate('task/1', {targetUserId: 'u3'}, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/tasks/task%2F1/delegate',
      method: 'POST',
      body: JSON.stringify({targetUserId: 'u3'}),
    });

    await workflowApi.addCc('inst/1', {userIds: ['u4'], comment: 'FYI'}, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/instances/inst%2F1/cc',
      method: 'POST',
      body: JSON.stringify({userIds: ['u4'], comment: 'FYI'}),
    });

    await workflowApi.remind('inst/1', {message: 'Please review'}, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/instances/inst%2F1/remind',
      method: 'POST',
      body: JSON.stringify({message: 'Please review'}),
    });
  });

  it('calls delegation CRUD endpoints accurately', async () => {
    const controller = new AbortController();
    const cmd = {
      delegateId: 'u2',
      definitionKey: 'leave',
      startAt: '2026-01-01T00:00:00Z',
      endAt: '2026-01-10T00:00:00Z',
      enabled: true,
    };

    await workflowApi.delegations(true, 0, 50, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/delegations?includeAll=true&page=0&size=50',
      method: 'GET',
    });

    await workflowApi.createDelegation(cmd, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/delegations',
      method: 'POST',
      body: JSON.stringify(cmd),
    });

    await workflowApi.updateDelegation('del/1', cmd, controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/delegations/del%2F1',
      method: 'PUT',
      body: JSON.stringify(cmd),
    });

    await workflowApi.deleteDelegation('del/1', controller.signal);
    expect(lastCall()).toMatchObject({
      url: '/workflow/delegations/del%2F1',
      method: 'DELETE',
    });
  });
});
