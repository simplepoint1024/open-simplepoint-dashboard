import {describe, expect, it} from 'vitest';
import {
  accessTypes,
  contextNames,
  expressionLabels,
  expressionWords,
  permissionLabels,
  scopeTypes,
  type PermissionPresentation,
} from './permissionLabels.ts';
import {createTranslator} from './translator.ts';

describe('permissionLabels and expressionLabels', () => {
  const baseWords = {
    AND: '且',
    OR: '或',
    NOT: '非',
    IN: '属于',
    IS: '为',
    NULL: '空值',
    CONTAINS: '包含',
    TRUE: '是',
    FALSE: '否',
    UNKNOWN: '未知字段',
  };

  it('exports expected permission constants and expressionWords translations', () => {
    expect(scopeTypes).toEqual(['ALL', 'SELF', 'DEPT', 'DEPT_AND_BELOW', 'CUSTOM', 'EXPRESSION', 'DENY']);
    expect(accessTypes).toEqual(['EDITABLE', 'VISIBLE', 'MASKED', 'HIDDEN']);
    expect(contextNames).toEqual(['user.id', 'tenant.id', 'user.organizationId', 'user.organizationIds']);

    const t = createTranslator({
      'permissions.expression.AND': '且',
      'permissions.expression.TRUE': '是',
    });
    const words = expressionWords(t);
    expect(words.AND).toBe('且');
    expect(words.TRUE).toBe('是');
    expect(words.OR).toBe('…');
    expect(Object.keys(words)).toHaveLength(10);
  });

  describe('permissionLabels', () => {
    const t = createTranslator({
      'permissions.unavailable': 'Unavailable',
      'permissions.unnamedField': 'Unnamed field',
      'permissions.fieldGroup': 'Fields {number}',
      'permissions.configuredRule': 'Configured rule',
      'permissions.unnamedOption': 'Unnamed option {number}',
      'permissions.scope.ALL': 'All records',
      'permissions.access.MASKED': 'Masked',
      'permissions.context.user.id': 'Current user',
      'permissions.fields.name': 'Common Name',
      'permissions.models.Order': 'Order Model',
      'permissions.values.GLOBAL': 'Global Value',
      'people.page': 'People Directory',
      'people.name': 'Full Name',
      'people.title.department': 'Department Title',
      'people.title.status.ACTIVE': 'Active Exact',
      'people.type.INTERNAL': 'Internal Member',
      'people.kind.external': 'External Kind',
      'org.hq': 'Headquarters',
      'rule.data.1': 'Regional Data Scope',
      'rule.field.1': 'Sensitive Field Rule',
      'i18n.nested': 'i18n:still.prefixed',
    });

    const presentation: PermissionPresentation = {
      pages: {
        'people.view': {
          title: 'i18n:people.page',
          models: [
            {
              model: 'com.acme.Order',
              properties: {
                nickname: {title: 'i18n:people.name'},
                department: {title: 'department'},
                plainHuman: {title: '工作明细 / 工时'},
                unsafeIdent: {title: 'com.acme.internal_code'},
                missingI18n: {title: 'i18n:missing.field.key'},
                localized: {
                  title: '工作明细 / 工时',
                  titleLocalization: {
                    defaultValue: '工作明细 / 工时',
                    defaultLocale: 'zh-CN',
                    translations: {en: 'Work items / Hours', ja: '作業明細 / 工数'},
                  },
                },
              },
            },
          ],
        },
        'missing.view': {title: 'i18n:missing.page', models: []},
        'sameCode.view': {title: 'sameCode.view', models: []},
        'literal.view': {title: 'Literal Page Title', models: []},
      },
      dataRules: {
        d1: 'i18n:rule.data.1',
        d2: 'Literal Data Rule',
        d3: 'i18n:missing.rule',
      },
      fieldRules: {
        f1: 'i18n:rule.field.1',
        f2: '***',
      },
      organizations: {
        hq: 'i18n:org.hq',
        branch: 'Shanghai Branch',
        bad: 'i18n:i18n.nested',
      },
    };

    it('resolves titles, pages, scopes, accesses, contexts, models, organizations, rules, and options safely', () => {
      const display = permissionLabels(t, presentation, 'en-US');

      // title
      expect(display.title('i18n:people.page')).toBe('People Directory');
      expect(display.title('i18n:missing.key')).toBe('Unavailable');
      expect(display.title('i18n:i18n.nested', 'Custom Fallback')).toBe('Custom Fallback');
      expect(display.title('Plain Title')).toBe('Plain Title');
      expect(display.title(undefined, 'Empty Fallback')).toBe('Empty Fallback');
      expect(display.title('')).toBe('Unavailable');

      // page
      expect(display.page('people.view')).toBe('People Directory');
      expect(display.page('literal.view')).toBe('Literal Page Title');
      expect(display.page('missing.view')).toBe('Unavailable');
      expect(display.page('sameCode.view')).toBe('Unavailable');
      expect(display.page('unknown.view')).toBe('Unavailable');

      // scope / access / context
      expect(display.scope('ALL')).toBe('All records');
      expect(display.scope('UNKNOWN')).toBe('Unavailable');
      expect(display.access('MASKED')).toBe('Masked');
      expect(display.access('OTHER')).toBe('Unavailable');
      expect(display.context('user.id')).toBe('Current user');
      expect(display.context('user.secret')).toBe('Unavailable');

      // model
      expect(display.model('com.acme.Order', 0)).toBe('Order Model');
      expect(display.model('com.acme.UnknownDomain', 2)).toBe('Fields 3');

      // organizations
      expect(display.organizations(undefined)).toBe('—');
      expect(display.organizations([])).toBe('—');
      expect(display.organizations(['hq', 'branch', 'unknown', 'bad'])).toBe(
        'Headquarters、Shanghai Branch、Unavailable、Unavailable',
      );

      // rule
      expect(display.rule(null, 'data')).toBe('—');
      expect(display.rule(undefined, 'field')).toBe('—');
      expect(display.rule('', 'data')).toBe('—');
      expect(display.rule('d1', 'data')).toBe('Regional Data Scope');
      expect(display.rule('d2', 'data')).toBe('Literal Data Rule');
      expect(display.rule('d3', 'data')).toBe('Configured rule');
      expect(display.rule('missing', 'data')).toBe('Configured rule');
      expect(display.rule('f1', 'field')).toBe('Sensitive Field Rule');
      expect(display.rule('f2', 'field')).toBe('***');
      expect(display.rule('missing', 'field')).toBe('Configured rule');

      // option fallback chain
      expect(display.option('ACTIVE', 'people.title.status', 0)).toBe('Active Exact');
      expect(display.option('INTERNAL', 'people.title.type', 0)).toBe('Internal Member');
      expect(display.option('EXTERNAL', 'people.title.kind', 0)).toBe('External Kind');
      expect(display.option('GLOBAL', 'people.title.any', 0)).toBe('Global Value');
      expect(display.option('UNMAPPED', 'people.title.any', 4)).toBe('Unnamed option 5');
    });

    it('resolves fields via localization, i18n title, page namespace, commonFields, safeText, and unnamed fallback', () => {
      const displayEn = permissionLabels(t, presentation, 'en-US');
      const displayJa = permissionLabels(t, presentation, 'ja-JP');
      const displayFr = permissionLabels(t, presentation, 'fr-FR');

      const localizedMeta = presentation.pages['people.view'].models[0].properties.localized;
      expect(displayEn.field('stable-id', localizedMeta)).toBe('Work items / Hours');
      expect(displayJa.field('stable-id', localizedMeta)).toBe('作業明細 / 工数');
      expect(displayFr.field('stable-id', localizedMeta)).toBe('工作明细 / 工时');

      // i18n: metadata title
      expect(displayEn.field('nickname', {title: 'i18n:people.name'})).toBe('Full Name');
      // missing i18n: title falls through to page namespace
      expect(displayEn.field('department', {title: 'i18n:missing.key'}, 'people.view')).toBe('Department Title');
      // common field fallback
      expect(displayEn.field('name', undefined, 'other.view')).toBe('Common Name');
      // safe literal text distinct from field name
      expect(displayEn.field('plainHuman', {title: '工作明细 / 工时'})).toBe('工作明细 / 工时');
      // unsafe identifier-like title or equal to field name falls back to unnamedField
      expect(displayEn.field('unsafeIdent', {title: 'com.acme.internal_code'})).toBe('Unnamed field');
      expect(displayEn.field('same', {title: 'same'})).toBe('Unnamed field');
      expect(displayEn.field('missing', {title: 'i18n:missing.key'})).toBe('Unnamed field');
      expect(displayEn.field('missing')).toBe('Unnamed field');
    });

    it('caches page and global model indexes for fieldKey lookups and preserves first-alias precedence', () => {
      let propertyReads = 0;
      const makeModel = (model: string, title: string) => ({
        model,
        get properties() {
          propertyReads += 1;
          return {secret: {title}};
        },
      });

      const data: PermissionPresentation = {
        pages: {
          a: {
            title: 'Page A',
            models: [makeModel('one.Shared', '首个字段'), makeModel('two.Shared', '第二字段')],
          },
          b: {
            title: 'Page B',
            models: [makeModel('three.Shared', '其他页面字段')],
          },
        },
        dataRules: {},
        fieldRules: {},
        organizations: {},
      };

      const display = permissionLabels(createTranslator({}), data);
      expect(display.fieldKey('Shared#secret', 'a')).toBe('首个字段');
      expect(display.fieldKey('two.Shared#secret', 'a')).toBe('第二字段');
      expect(display.fieldKey('Shared#secret', 'b')).toBe('其他页面字段');
      expect(display.fieldKey('Shared#secret')).toBe('首个字段');
      expect(display.fieldKey('Shared#secret', 'nonexistent.page')).toBe('首个字段');
      expect(display.fieldKey('Unknown#missing', 'a')).toBe('未命名字段');

      const readsBefore = propertyReads;
      for (let i = 0; i < 20; i += 1) {
        expect(display.fieldKey('two.Shared#secret', 'a')).toBe('第二字段');
      }
      expect(propertyReads - readsBefore).toBe(20);

      // Handles undefined data safely
      const emptyDisplay = permissionLabels(t);
      expect(emptyDisplay.fieldKey('com.acme.Order#unknown')).toBe('Unnamed field');
    });
  });

  describe('expressionLabels', () => {
    it('encodes and decodes fields, variables, keywords, quoted strings, and scientific numbers', () => {
      const labels = expressionLabels(
        {name: '名称', score: '分数', enabled: '启用', active: '有效'},
        {'user.id': '当前用户', 'tenant.id': '当前租户'},
        baseWords,
      );

      const source = 'name = "AND name $user.id \\"是\\"" AND score >= -1.5e3 OR name = $user.id AND active = false';
      const encoded = labels.encode(source);
      expect(encoded).toContain('【名称】');
      expect(encoded).toContain('【分数】');
      expect(encoded).toContain('@【当前用户】');
      expect(encoded).toContain('-1.5e3');
      expect(encoded).toContain('"AND name $user.id \\"是\\""');

      expect(labels.decode(encoded).replace(/ +/g, ' ').trim()).toBe(
        'name = "AND name $user.id \\"是\\"" AND score >= -1.5e3 OR name = $user.id AND active = false',
      );
      expect(labels.decode('【名称】="x"且【启用】=是')).toBe('name="x" AND enabled=true');

      // Unknown context variable and unknown field encode using words.UNKNOWN and fail decoding
      expect(labels.encode('$user.unknown')).toBe('@【未知字段】');
      expect(labels.encode('secretField = 1')).toBe('【未知字段】 = 1');
      expect(() => labels.decode(labels.encode('secretField = 1'))).toThrow('Unknown expression label');
    });

    it('disambiguates duplicate field and context labels and enforces English word boundaries when decoding', () => {
      const dup = expressionLabels(
        {b: '名称', a: '名称'},
        {'user.b': '组织', 'user.a': '组织'},
        baseWords,
      );
      expect(dup.fields).toEqual({a: '名称', b: '名称 (2)'});
      expect(dup.contexts).toEqual({'user.a': '组织', 'user.b': '组织 (2)'});
      expect(dup.decode(dup.encode('a = b AND a = $user.b'))).toBe('a = b  AND  a = $user.b');

      // ASCII word keywords must respect trailing word boundaries
      const englishWords = {
        AND: 'AND',
        OR: 'OR',
        NOT: 'NOT',
        IN: 'IN',
        IS: 'IS',
        NULL: 'NULL',
        CONTAINS: 'CONTAINS',
        TRUE: 'TRUE',
        FALSE: 'FALSE',
        UNKNOWN: 'UNKNOWN',
      };
      const asciiLabels = expressionLabels({status: 'Status'}, {}, englishWords);
      expect(asciiLabels.decode('【Status】 IN ("A")')).toBe('status  IN  ("A")');
      expect(asciiLabels.decode('【Status】 IS NULL').replace(/\s+/g, ' ').trim()).toBe('status IS NULL');
      expect(() => asciiLabels.decode('【Status】 INVALID ("A")')).toThrow('Unknown expression label');
      expect(() => asciiLabels.decode('【Status】="unterminated')).toThrow('Incomplete string');
    });
  });
});
