import assert from 'node:assert/strict';
import test from 'node:test';
import {
  ALL_ORG_KEY,
  attachOrgTreeChildren,
  buildExportFilename,
  buildExternalContactInput,
  buildFavoriteRowKey,
  buildMemberProfileUpdateCommand,
  buildMyProfileUpdateCommand,
  enrichExternalContactsTableSchema,
  enrichFavoriteContactsTableSchema,
  extractErrorMessage,
  formatAvatarInitial,
  formatCompanyDepartment,
  formatOrgBreadcrumbPath,
  hasVisibilityUpdate,
  normalizeExternalScope,
  normalizeFieldVisibility,
  normalizeSearchKeyword,
  patchMemberDetailFavorite,
  resolveDefaultContactsTab,
  resolvePrivacyFieldDisplay,
  resolveSelectedOrgId,
  visibilityTone,
} from './model.ts';

test('attachOrgTreeChildren attaches children immutably at root and nested levels', () => {
  const initial = [
    {
      key: 'root-1',
      children: [{key: 'child-1'}],
    },
    {key: 'root-2'},
  ];

  const updated = attachOrgTreeChildren(initial, 'child-1', [{key: 'grand-1'}]);
  assert.deepEqual(updated[0].children?.[0].children, [{key: 'grand-1'}]);
  assert.equal(initial[0].children?.[0].children, undefined);

  const unchanged = attachOrgTreeChildren(initial, 'missing', [{key: 'x'}]);
  assert.deepEqual(unchanged, initial);
});

test('resolveSelectedOrgId, resolveDefaultContactsTab, and normalizeSearchKeyword handle edge cases', () => {
  assert.equal(resolveSelectedOrgId([]), undefined);
  assert.equal(resolveSelectedOrgId([ALL_ORG_KEY]), undefined);
  assert.equal(resolveSelectedOrgId(['org-42']), 'org-42');
  assert.equal(resolveSelectedOrgId([100]), '100');

  assert.equal(resolveDefaultContactsTab({organizationDirectoryEnabled: true}), 'organization');
  assert.equal(resolveDefaultContactsTab({organizationDirectoryEnabled: false}), 'external');

  assert.equal(normalizeSearchKeyword('  alice  '), 'alice');
  assert.equal(normalizeSearchKeyword('   '), undefined);
  assert.equal(normalizeSearchKeyword(null), undefined);
});

test('formatting helpers handle initials, company/department pairs, and org breadcrumb paths', () => {
  assert.equal(formatAvatarInitial('alice'), 'A');
  assert.equal(formatAvatarInitial(' 张三 '), '张');
  assert.equal(formatAvatarInitial(''), '');
  assert.equal(formatAvatarInitial(null), '');

  assert.equal(formatCompanyDepartment('Acme Corp', 'Engineering'), 'Acme Corp · Engineering');
  assert.equal(formatCompanyDepartment('Acme Corp', null), 'Acme Corp');
  assert.equal(formatCompanyDepartment('', 'Sales'), 'Sales');
  assert.equal(formatCompanyDepartment('  ', undefined), '-');

  assert.equal(
    formatOrgBreadcrumbPath([{name: 'Group'}, {name: 'Platform'}, {name: 'Frontend'}], 'Fallback'),
    'Group / Platform / Frontend',
  );
  assert.equal(formatOrgBreadcrumbPath([], 'Fallback Org'), 'Fallback Org');
  assert.equal(formatOrgBreadcrumbPath([], null), '-');
});

test('privacy display helpers respect VISIBLE, MASKED, and HIDDEN states without leaking values', () => {
  assert.equal(visibilityTone('VISIBLE'), 'success');
  assert.equal(visibilityTone('MASKED'), 'warning');
  assert.equal(visibilityTone('HIDDEN'), 'neutral');

  assert.deepEqual(
    resolvePrivacyFieldDisplay({
      value: '+8613800138000',
      visibility: 'VISIBLE',
      hiddenText: '已隐藏',
      formatValue: v => `fmt:${v}`,
    }),
    {text: 'fmt:+8613800138000', masked: false, hidden: false},
  );

  assert.deepEqual(
    resolvePrivacyFieldDisplay({
      value: '138****8000',
      visibility: 'MASKED',
      hiddenText: '已隐藏',
    }),
    {text: '138****8000', masked: true, hidden: false},
  );

  assert.deepEqual(
    resolvePrivacyFieldDisplay({
      value: null,
      visibility: 'HIDDEN',
      hiddenText: '已隐藏',
    }),
    {text: '已隐藏', masked: false, hidden: true},
  );

  assert.deepEqual(
    resolvePrivacyFieldDisplay({
      value: null,
      visibility: 'VISIBLE',
      hiddenText: '已隐藏',
    }),
    {text: '-', masked: false, hidden: false},
  );
});

test('favorite row keys, export filenames, and optimistic favorite patching work cleanly', () => {
  assert.equal(buildFavoriteRowKey({targetType: 'MEMBER', targetId: 'u-1'}), 'MEMBER:u-1');
  assert.equal(buildFavoriteRowKey({targetType: 'EXTERNAL', targetId: 'e-9'}), 'EXTERNAL:e-9');

  assert.equal(buildExportFilename('csv', 'organization'), 'contacts-organization.csv');
  assert.equal(buildExportFilename('vcard', 'external'), 'contacts-external.vcf');

  const detail = {
    userId: 'u-1',
    name: 'Alice',
    departmentLeader: false,
    phoneVisibility: 'VISIBLE',
    phoneVisible: true,
    emailVisibility: 'VISIBLE',
    emailVisible: true,
    self: false,
    favorite: false,
    orgPath: [],
    canEditProfile: false,
  };
  const patched = patchMemberDetailFavorite(detail, 'MEMBER', 'u-1', false);
  assert.equal(patched?.favorite, true);
  assert.equal(detail.favorite, false);
  assert.equal(patchMemberDetailFavorite(detail, 'EXTERNAL', 'u-1', false), detail);
  assert.equal(patchMemberDetailFavorite(detail, 'MEMBER', 'u-2', false), detail);
  assert.equal(patchMemberDetailFavorite(null, 'MEMBER', 'u-1', false), null);
});

test('profile and external contact form payload builders enforce types and defaults', () => {
  assert.equal(normalizeFieldVisibility('MASKED'), 'MASKED');
  assert.equal(normalizeFieldVisibility('INVALID'), undefined);
  assert.equal(normalizeExternalScope('SHARED'), 'SHARED');
  assert.equal(normalizeExternalScope('UNKNOWN'), 'PERSONAL');

  const myProfile = buildMyProfileUpdateCommand({
    jobTitle: 'Staff Engineer',
    workLocation: 'Beijing',
    phoneVisibility: 'MASKED',
  });
  assert.deepEqual(myProfile, {
    jobTitle: 'Staff Engineer',
    employeeNo: null,
    workPhone: null,
    workEmail: null,
    workLocation: 'Beijing',
    phoneVisibility: 'MASKED',
    emailVisibility: 'VISIBLE',
  });
  assert.equal(hasVisibilityUpdate(myProfile), true);

  const memberProfileNoVis = buildMemberProfileUpdateCommand({jobTitle: 'PM'});
  assert.equal(memberProfileNoVis.phoneVisibility, undefined);
  assert.equal(memberProfileNoVis.emailVisibility, undefined);
  assert.equal(hasVisibilityUpdate(memberProfileNoVis), false);

  const external = buildExternalContactInput({
    scopeType: 'SHARED',
    name: '  Bob Vendor  ',
    company: 'Partner Ltd',
    phone: '13900001111',
  });
  assert.deepEqual(external, {
    scopeType: 'SHARED',
    name: 'Bob Vendor',
    company: 'Partner Ltd',
    department: null,
    jobTitle: null,
    phone: '13900001111',
    email: null,
    groupName: null,
    address: null,
    remark: null,
  });
});

test('extractErrorMessage extracts Error or message objects and falls back safely', () => {
  assert.equal(extractErrorMessage(new Error('timeout'), 'fallback'), 'timeout');
  assert.equal(extractErrorMessage({message: 'forbidden'}, 'fallback'), 'forbidden');
  assert.equal(extractErrorMessage({message: ''}, 'fallback'), 'fallback');
  assert.equal(extractErrorMessage(undefined, 'fallback'), 'fallback');
});

test('schema enrichment helpers localize enum filters and hide internal columns cleanly', () => {
  const externalSchema = {
    type: 'object',
    properties: {
      scopeType: {
        type: 'string',
        enum: ['PERSONAL', 'SHARED'],
        'x-ui': {'x-list-visible': 'true'},
      },
    },
  };
  const enrichedOrg = enrichExternalContactsTableSchema(externalSchema, {
    personal: '个人私有',
    shared: '企业共享',
    hideScopeColumn: false,
  });
  assert.equal(enrichedOrg.properties?.scopeType.enum, undefined);
  assert.deepEqual(enrichedOrg.properties?.scopeType.oneOf, [
    {const: 'PERSONAL', title: '个人私有'},
    {const: 'SHARED', title: '企业共享'},
  ]);
  assert.equal(enrichedOrg.properties?.scopeType['x-ui']['x-list-visible'], 'true');

  const enrichedPersonal = enrichExternalContactsTableSchema(externalSchema, {
    personal: '个人私有',
    shared: '企业共享',
    hideScopeColumn: true,
  });
  assert.equal(enrichedPersonal.properties?.scopeType['x-ui']['x-list-visible'], 'false');
  // Original schema must not be mutated
  assert.deepEqual(externalSchema.properties.scopeType.enum, ['PERSONAL', 'SHARED']);

  const favoriteSchema = {
    type: 'object',
    properties: {
      id: {type: 'string', 'x-ui': {'x-list-visible': 'true'}},
      targetType: {type: 'string', enum: ['MEMBER', 'EXTERNAL']},
    },
  };
  const enrichedFav = enrichFavoriteContactsTableSchema(favoriteSchema, {
    member: '企业通讯录',
    external: '外部联系人',
  });
  assert.deepEqual(enrichedFav.properties?.targetType.oneOf, [
    {const: 'MEMBER', title: '企业通讯录'},
    {const: 'EXTERNAL', title: '外部联系人'},
  ]);
  assert.equal(enrichedFav.properties?.id['x-ui']['x-list-visible'], 'false');
});
