import {fixtureSchema, fixturePage} from './query-fixture.mjs';
import assert from 'node:assert/strict';

export const appWorkbenchRoute = {id: 'app-workbench-test', code: 'app.workbench.view', type: 'PAGE', routeKind: 'item',
  path: '/smoke/app-workbench', component: 'app/Workbench', label: '应用工作台测试', scopeTypes: ['TENANT'], requireOrgTenant: true};
const base = '/app/applications';
const fields = {name: {type: 'string', label: '应用名称'}, description: {type: 'string'}, mainPageName: {type: 'string'},
  attachedPageCount: {type: 'integer'}, status: {type: 'string'}, updatedAt: {type: 'date-time'}};

export function createAppWorkbenchFixture() {
  const applications = Array.from({length: 521}, (_, index) => ({id: 'app-' + index, name: 'Application' + index,
    description: 'actual metadata ' + index, status: index === 0 ? 'PUBLISHED' : 'DRAFT', mainPageName: 'Main' + index, attachedPageCount: index === 0 ? 3 : 0,
    updatedAt: '2026-10-10T00:00:00Z'}));
  const pages = new Map(applications.map((app, index) => [app.id, Array.from({length: index === 0 ? 4 : 1}, (_, page) => ({
    id: app.id + '-page-' + page, name: page === 0 ? app.mainPageName : 'Page' + page, sortOrder: page * 10,
    kind: page === 0 ? 'MAIN' : 'ATTACHED', status: 'DRAFT', resourceRegistered: false, updatedAt: app.updatedAt,
  }))]));
  const forms = ['Released form A', 'Released form B'].map((name, index) => ({
    id: 'form-' + index, applicationId: 'app-0', code: 'form_' + index, name, status: 'PUBLISHED',
    latestVersion: 1, publishedVersion: 1, draftRevision: 1,
  }));
  pages.get('app-0').slice(0, 3).forEach((page, index) => Object.assign(page, {
    formId: forms[index === 2 ? 1 : 0].id, status: 'PUBLISHED', resourceRegistered: true, canOpen: true,
    runtimePath: '/app/runtime/app-0/' + page.id,
  }));
  const localize = defaultValue => ({defaultValue, defaultLocale: 'en-US', translations: {}});
  const configurations = new Map();
  const navigation = id => {
    const previous = configurations.get(id);
    const app = applications.find(item => item.id === id);
    const directories = id === 'app-0' ? [
      {id: 'orders', name: localize('Orders'), icon: 'FolderOutlined'},
      {id: 'archive', name: localize('Archive'), icon: 'FolderOutlined'},
    ] : [];
    const configuration = previous?.configuration ?? {name: localize(app.name), directories, pages: []};
    return {revision: previous?.revision ?? 0, pending: false, configuration: {...configuration,
      pages: pages.get(id).map(page => configuration.pages.find(value => value.id === page.id)
        ?? {id: page.id, name: localize(page.name)})}};
  };
  let active = false, tenant, mode = 'all', fail;
  const requests = [], writes = [], navigationWrites = [], offlineWrites = [], executionWrites = [];
  const bundleExports = [], bundlePreviews = [], bundleImports = [];
  let ruleRevision = 1, grantsEnabled = true;
  const binding = {formVersion: 1, definitionId: 'process', definitionVersion: 1};
  const draft = {action: 'REQUEST_EXTERNAL_RESULT', external: {clientId: 'ext-service'}};
  const selection = {events: ['APPROVED'], fields: ['subject'], details: {}, mode: 'REFERENCE'};
  const executionMode = process.env.MF_SMOKE_APP_EXECUTION_ONLY === '1';
  const submissionsPath = '/app/runtime/applications/app-0/pages/app-0-page-2/submissions';
  const payload = async req => {
    let raw = ''; for await (const chunk of req) raw += chunk;
    return JSON.parse(raw);
  };
  return {requests, writes, applications, pages, navigationWrites, offlineWrites, executionWrites,
    bundleExports, bundlePreviews, bundleImports,
    enable(id) {active = true; tenant = id;}, mode(value) {mode = value;}, failWrite(path) {fail = path;},
    async handle(req, url, respond, expectedFailure) {
      if (!active) return false;
      if (executionMode && [submissionsPath, submissionsPath + '/definitions'].includes(url.pathname)) {
        assert.equal(req.headers['x-tenant-id'], tenant);
        const content = url.pathname.endsWith('/definitions') ? [{id: 'process', name: '审批流程', version: 1}]
          : [{id: 'a'.repeat(64), title: '验收申请'}];
        return respond({content, page: 0, size: 20, totalElements: 1}), true;
      }
      if (!(url.pathname === base || url.pathname.startsWith(base + '/'))) return false;
      if (req.headers['x-tenant-id'] !== tenant) throw Error('App workbench lost its actual tenant context');
      const path = url.pathname; requests.push({path, method: req.method, params: new URLSearchParams(url.searchParams)});
      if (path === base + '/schema') return respond(fixtureSchema(fields)), true;
      if (path === base + '/permissions') {
        if (mode === 'denied') {expectedFailure(503); return respond({message: '应用权限读取失败（测试）'}, 503), true;}
        return respond({canCreateApplication: ['all', 'create'].includes(mode), canAddPage: ['all', 'page'].includes(mode),
          canDesignForm: mode === 'all', canManageForms: mode === 'all',
          canExportApplication: true, canImportApplication: mode === 'all'}), true;
      }
      if (path === base + '/bundles/preview' && req.method === 'POST') {
        assert.equal(mode, 'all');
        const data = await payload(req);
        assert.equal(data.bundle?.formatVersion, 'simplepoint.app.bundle/v1');
        bundlePreviews.push(data);
        return respond({
          formatVersion: data.bundle.formatVersion,
          source: data.bundle.source ?? 'DRAFT',
          checksumValid: true,
          applicationName: data.overrides?.name || data.bundle.application.name,
          pageCount: data.bundle.pages.length,
          formCount: data.bundle.forms.length,
          navigationDirectoryCount: data.bundle.navigation?.directories?.length ?? 0,
          formCodes: data.bundle.forms.map(form => form.code),
          rebindItems: data.bundle.rebindItems ?? [],
        }), true;
      }
      if (path === base + '/bundles/import' && req.method === 'POST') {
        assert.equal(mode, 'all');
        const data = await payload(req);
        assert.equal(data.bundle?.formatVersion, 'simplepoint.app.bundle/v1');
        bundleImports.push(data);
        const importedName = data.overrides?.name || data.bundle.application.name;
        const importedId = 'app-imported-' + bundleImports.length;
        const importedApp = {
          id: importedId,
          name: importedName,
          nameLocalization: data.overrides?.nameLocalization ?? data.bundle.application.nameLocalization,
          description: data.overrides?.description ?? data.bundle.application.description,
          mainPageName: data.bundle.pages[0]?.name ?? 'Main',
          attachedPageCount: Math.max(0, data.bundle.pages.length - 1),
          status: 'DRAFT',
          updatedAt: '2026-12-10T00:00:00Z',
        };
        applications.unshift(importedApp);
        pages.set(importedId, data.bundle.pages.map((page, index) => ({
          id: `${importedId}-page-${index}`,
          name: page.name,
          nameLocalization: page.nameLocalization,
          kind: page.kind,
          status: 'DRAFT',
          sortOrder: page.sortOrder ?? index * 10,
          resourceRegistered: false,
          canOpen: false,
          updatedAt: importedApp.updatedAt,
        })));
        return respond({
          applicationId: importedId,
          name: importedName,
          status: 'DRAFT',
          pageCount: data.bundle.pages.length,
          formCount: data.bundle.forms.length,
          rebindItems: data.bundle.rebindItems ?? [],
        }), true;
      }
      const [, owner, suffix] = path.match(/^\/app\/applications\/([^/]+)(.*)$/) ?? [];
      const rule = '/pages/app-0-page-2/execution-rule';
      const grants = '/pages/app-0-page-2/event-subscriptions';
      if (executionMode && suffix === rule + '/metadata') {
        const fields = [{id: 'subject', label: '主题', type: 'STRING', writable: true, masked: false},
          {id: 'date', label: '生效日', type: 'DATE', writable: true, masked: false}];
        return respond({formId: 'form-1', formVersion: 1, actions: ['NONE', 'REQUEST_EXTERNAL_RESULT'], references: [],
          fields, details: [], writeback: {fields: fields.map(field => ({field, storageMode: 'STORED', choices: []})), details: []},
          externalClients: ['ext-service']}), true;
      }
      if (executionMode && suffix === rule + '/workflow-nodes') {
        return respond({approvals: [{id: 'manager', label: '部门审批'}], waits: []}), true;
      }
      if (executionMode && suffix === rule && req.method === 'GET') {
        assert.equal(url.searchParams.get('definitionId'), binding.definitionId);
        return respond({draftRevision: ruleRevision, draft, versions: []}), true;
      }
      if (executionMode && suffix === rule && req.method === 'PUT') {
        const data = await payload(req);
        assert.deepEqual(data, {binding, expectedRevision: ruleRevision, spec: draft});
        executionWrites.push('save');
        return respond(++ruleRevision), true;
      }
      if (executionMode && suffix === rule + '/preview') {
        const data = await payload(req);
        if (data.spec.plan) {
          const [step] = data.spec.plan.steps;
          assert.match(step.key, /^[a-f0-9-]{36}$/);
          const assignments = [{target: {fieldId: 'date'}, value: {source: 'DECIDED_AT'}}];
          assert.deepEqual(data, {binding, submissionId: 'a'.repeat(64), spec: {action: 'NONE', plan: {steps: [{
            key: step.key, label: '回写确认日期', trigger: {kind: 'APPROVED'}, writeback: {conflict: 'PROTECT_FIELDS', assignments},
          }]}}});
          executionWrites.push('preview-plan');
          return respond({action: 'NONE', matched: true, input: {steps: [{step: step.key, label: step.label,
            trigger: step.trigger, matched: true, assignments, changes: []}]}}), true;
        }
        assert.deepEqual(data, {binding, spec: draft, submissionId: 'a'.repeat(64)});
        executionWrites.push('preview');
        return respond({action: draft.action, matched: true, input: {userId: 'accepted-sample'}}), true;
      }
      if (executionMode && suffix === rule + '/publish') {
        assert.deepEqual(await payload(req), {binding, expectedRevision: ruleRevision});
        executionWrites.push('publish');
        return respond({version: 1, spec: draft, publishedAt: '2026-12-02T09:00:00Z'}), true;
      }
      const runtime = {formId: 'form-1', formVersion: 1};
      const historicalId = 'f'.repeat(64);
      if (executionMode && suffix === grants + '/history' && req.method === 'GET') {
        const content = executionWrites.includes('historical-revoke') ? [] : [{id: historicalId, clientId: 'old-service',
          formId: 'form-0', formVersion: 1, revision: 6, changedAt: '2026-12-01T08:00:00Z'}];
        return respond({content, totalElements: content.length}), true;
      }
      if (executionMode && suffix === grants + '/history/' + historicalId + '/revocation' && req.method === 'PUT') {
        assert.equal(url.searchParams.get('revision'), '6');
        executionWrites.push('historical-revoke');
        return respond(null), true;
      }
      const management = () => ({clientId: 'ext-service', grant: {revision: grantsEnabled ? 2 : 3,
        allowed: grantsEnabled ? selection : null, selected: grantsEnabled ? selection : null},
        queued: 0, confirmed: 3, suppressed: 0, lastConfirmation: '2026-12-02T09:00:00Z'});
      if (executionMode && suffix === grants && req.method === 'GET') {
        return respond({runtime, fields: {fields: [{id: 'subject', label: '主题', type: 'STRING',
          writable: true, masked: false}], details: [], canCreate: true, canStartProcess: true},
          inbound: {}, services: [management()]}), true;
      }
      if (executionMode && suffix === grants && req.method === 'PUT') {
        assert.deepEqual(await payload(req), {clientId: 'ext-service', expectedRevision: 2, runtime, allowed: null, inbound: null});
        grantsEnabled = false;
        executionWrites.push('revoke');
        return respond(management().grant), true;
      }
      if (suffix === '/bundle' && req.method === 'GET') {
        const app = applications.find(item => item.id === owner);
        const source = url.searchParams.get('source') || 'DRAFT';
        bundleExports.push({applicationId: owner, source});
        return respond({
          formatVersion: 'simplepoint.app.bundle/v1',
          source,
          exportedAt: '2026-12-10T00:00:00Z',
          checksum: 'b'.repeat(64),
          application: {
            name: app.name,
            nameLocalization: localize(app.name),
            description: app.description,
            navigationGroup: true,
          },
          pages: [
            {pageKey: 'main', name: app.mainPageName, kind: 'MAIN', sortOrder: 0, formCode: 'form_0'},
            {pageKey: 'page-1', name: 'Page1', kind: 'ATTACHED', sortOrder: 10, formCode: 'form_1'},
          ],
          navigation: {
            name: localize(app.name),
            directories: [{directoryKey: 'orders', name: localize('Orders'), icon: 'FolderOutlined', sort: 0}],
            pages: [{pageKey: 'main', sort: 1}],
          },
          forms: [
            {code: 'form_0', name: 'Released form A', document: {contractVersion: '1.0'}},
            {code: 'form_1', name: 'Released form B', document: {contractVersion: '1.0'}},
          ],
          rebindItems: [
            {kind: 'FORM_RELATION', scope: 'SAME_APPLICATION', formCode: 'form_0', identifier: 'rel_1', fieldId: 'ref_id', targetFormCode: 'form_1', detail: 'MANY_TO_ONE'},
            {kind: 'NAVIGATION_DIRECTORY', scope: 'SAME_APPLICATION', identifier: 'orders', detail: 'Orders'},
          ],
        }), true;
      }
      if (suffix === '/navigation' && req.method === 'GET') return respond(navigation(owner)), true;
      if (suffix === '/navigation/directories') return respond({content: [], totalElements: 0}), true;
      if (suffix === '/navigation' && req.method === 'POST') {
        assert.equal(mode, 'all');
        let raw = ''; for await (const chunk of req) raw += chunk;
        const {expectedRevision, configuration} = JSON.parse(raw);
        assert.equal(expectedRevision, navigation(owner).revision);
        navigationWrites.push(configuration);
        configurations.set(owner, {revision: expectedRevision + 1, configuration});
        return respond(navigation(owner)), true;
      }
      if (suffix === '/forms/designer-contract') return respond({canCreate: true, canEdit: true, canPublish: true, components: []}), true;
      if (suffix === '/forms/removals/capability') return respond({enabled: true}), true;
      const formFields = {name: {type: 'string'}};
      if (suffix === '/forms/catalog/schema') {
        const schema = fixtureSchema(formFields);
        schema.buttons = [
          {key: 'design', sort: 1, text: '设计表单', argumentMinSize: 1, argumentMaxSize: 1, placement: 'row'},
          {key: 'open', sort: 2, text: '打开页面', argumentMinSize: 1, argumentMaxSize: 1, placement: 'row'},
          ...(executionMode ? [
            {key: 'executionRule', sort: 3, text: '审批执行规则', argumentMinSize: 1, argumentMaxSize: 1, placement: 'row'},
            {key: 'eventSubscriptions', sort: 4, text: '外部服务订阅', argumentMinSize: 1, argumentMaxSize: 1, placement: 'row'},
          ] : []),
          {key: 'offline', sort: 5, text: '下线', argumentMinSize: 1, argumentMaxSize: 100},
        ];
        return respond(schema), true;
      }
      if (suffix === '/forms/catalog') {
        const page = fixturePage(forms.filter(form => form.applicationId === owner), formFields, url);
        return respond({content: page.content, page: {number: page.page, size: page.size, totalElements: page.totalElements,
          totalPages: Math.ceil(page.totalElements / page.size)}}), true;
      }
      if (suffix === '/resource-lifecycle/offline-plan') {
        assert.equal(owner, 'app-0');
        const formIds = url.searchParams.getAll('formIds').flatMap(value => value.split(','));
        assert.deepEqual(formIds.sort(), forms.map(form => form.id));
        return respond(pages.get(owner).filter(page => formIds.includes(page.formId))
          .map(page => ({pageId: page.id, formId: page.formId, generation: 1, unfinishedSubmissions: 0, publicationPending: false}))), true;
      }
      if (suffix === '/resource-lifecycle/offline' && req.method === 'POST') {
        let raw = ''; for await (const chunk of req) raw += chunk;
        const data = JSON.parse(raw);
        offlineWrites.push(data);
        assert.equal(owner, 'app-0');
        assert.equal(data.pages.length, 3);
        assert.equal(new Set(data.pages.map(page => page.operationId)).size, 3);
        for (const entry of data.pages) {
          const page = pages.get(owner).find(value => value.id === entry.pageId);
          assert.equal(page.formId, entry.formId);
          assert.equal(entry.expectedGeneration, 1);
          page.status = 'OFFLINING';
          setTimeout(() => {page.status = 'OFFLINE';}, 1300);
        }
        return respond(data.pages.map(page => ({pageId: page.pageId, state: 'OFFLINING'}))), true;
      }
      if (req.method !== 'GET') {
        if (['readonly', 'denied'].includes(mode)) throw Error('Unauthorized app mutation');
        let raw = ''; for await (const chunk of req) raw += chunk;
        const data = JSON.parse(raw); if (!data.name.trim()) throw Error('App schema must reject blank names before the request');
        writes.push({path, data}); await new Promise(resolve => setTimeout(resolve, 350));
        if (fail === path) {fail = undefined; expectedFailure(503); return respond({message: '应用保存失败（测试）'}, 503), true;}
        if (path === base) {
          if (mode === 'page') throw Error('Add-page authority does not permit application creation');
          const app = {id: 'app-created', name: data.name, description: data.description, mainPageName: data.mainPageName,
            attachedPageCount: 0, status: 'DRAFT', updatedAt: '2026-10-10T00:00:00Z'};
          applications.unshift(app); pages.set(app.id, [{id: app.id + '-main', name: app.mainPageName, kind: 'MAIN', status: 'DRAFT',
            resourceRegistered: false, sortOrder: 0, updatedAt: app.updatedAt}]);
          return respond({application: app, pages: pages.get(app.id)}), true;
        }
        const id = path.slice(base.length + 1).replace(/\/pages$/, '');
        if (!pages.has(id) || mode === 'create') throw Error('Add-page authority and an actual captured application are required');
        const page = {id: id + '-page-created', name: data.name, description: data.description, kind: 'ATTACHED', status: 'DRAFT', resourceRegistered: false};
        pages.get(id).push(page); applications.find(app=>app.id===id).attachedPageCount++; return respond(page), true;
      }
      if (path === base) {
        return respond(fixturePage(applications, fields, url)), true;
      }
      const id = path.slice(base.length + 1); return respond({application: applications.find(app=>app.id===id), pages: pages.get(id)}), true;
    }};
}
