import {describe, expect, it} from 'vitest';
import {
  changedLocalizedDraft,
  localizedDraft,
  localizedTextSchema,
  localizeSchemaTitles,
} from './localizedSchema.ts';
import type {LocalizedText} from './localizedText.ts';

describe('localizedSchema', () => {
  describe('localizedTextSchema', () => {
    it('builds versioned JSON schema with default and custom maxLength', () => {
      const defaultSchema = localizedTextSchema('显示名称');
      expect(defaultSchema.type).toBe('object');
      expect(defaultSchema.title).toBe('显示名称');
      expect(defaultSchema.additionalProperties).toBe(false);
      expect(defaultSchema.required).toEqual(['defaultValue', 'defaultLocale', 'translations']);
      expect(defaultSchema.properties.defaultValue.maxLength).toBe(120);
      expect(defaultSchema.properties.translations.additionalProperties.maxLength).toBe(120);
      expect(defaultSchema['x-localized']).toEqual({version: 1, maxLength: 120, maxLanguages: 32});
      expect(defaultSchema['x-ui']).toEqual({'ui:field': 'LocalizedText'});

      const customSchema = localizedTextSchema('标题', 64);
      expect(customSchema.properties.defaultValue.maxLength).toBe(64);
      expect(customSchema['x-localized'].maxLength).toBe(64);
    });
  });

  describe('localizedDraft and changedLocalizedDraft', () => {
    it('materializes legacy drafts only when missing and preserves previous metadata when unchanged', () => {
      const draft = localizedDraft('订单', null, 'zh_CN');
      expect(draft).toEqual({defaultValue: '订单', defaultLocale: 'zh-CN', translations: {}});

      const existing: LocalizedText = {
        defaultValue: '订单',
        defaultLocale: 'zh-CN',
        translations: {en: 'Orders'},
      };
      expect(localizedDraft('忽略', existing, 'en-US')).toBe(existing);

      // Unchanged or undefined next keeps previous (including undefined/null for legacy snapshots)
      expect(changedLocalizedDraft('订单', undefined, undefined, 'zh-CN')).toBeUndefined();
      expect(changedLocalizedDraft('订单', null, draft, 'zh-CN')).toBeNull();
      expect(changedLocalizedDraft('订单', existing, structuredClone(existing), 'zh-CN')).toBe(existing);

      // Actual authored change returns next
      const updated: LocalizedText = {
        defaultValue: '订单',
        defaultLocale: 'zh-CN',
        translations: {en: 'Purchase Orders'},
      };
      expect(changedLocalizedDraft('订单', null, updated, 'zh-CN')).toBe(updated);
      expect(changedLocalizedDraft('订单', existing, updated, 'zh-CN')).toBe(updated);
    });
  });

  describe('localizeSchemaTitles', () => {
    it('returns primitives unchanged and recursively localizes nested schema structures without mutating input', () => {
      expect(localizeSchemaTitles(null, 'en-US')).toBeNull();
      expect(localizeSchemaTitles(undefined, 'en-US')).toBeUndefined();
      expect(localizeSchemaTitles('plain', 'en-US')).toBe('plain');
      expect(localizeSchemaTitles(42, 'en-US')).toBe(42);

      const titleLoc = (zh: string, en: string): LocalizedText => ({
        defaultValue: zh,
        defaultLocale: 'zh-CN',
        translations: {'zh-CN': zh, en},
      });

      const schema = {
        type: 'object',
        title: '根表单',
        'x-title-localization': titleLoc('根表单', 'Root Form'),
        properties: {
          name: {
            type: 'string',
            title: '名称',
            'x-title-localization': titleLoc('名称', 'Name'),
          },
          noTitleFallback: {
            type: 'string',
            title: 123 as unknown as string,
            'x-title-localization': {defaultValue: '', defaultLocale: 'zh-CN', translations: {}},
          },
          itemsList: {
            type: 'array',
            items: {
              type: 'object',
              title: '明细项',
              'x-title-localization': titleLoc('明细项', 'Line Item'),
            },
          },
          variant: {
            oneOf: [
              {title: '方案A', 'x-title-localization': titleLoc('方案A', 'Option A')},
              {title: '方案B'},
            ],
            anyOf: [{title: '任意', 'x-title-localization': titleLoc('任意', 'Any')}],
            allOf: [{title: '全部', 'x-title-localization': titleLoc('全部', 'All')}],
          },
        },
        $defs: {
          shared: {title: '共享定义', 'x-title-localization': titleLoc('共享定义', 'Shared Def')},
        },
        definitions: {
          legacy: {title: '旧定义', 'x-title-localization': titleLoc('旧定义', 'Legacy Def')},
        },
      };

      const snapshot = structuredClone(schema);
      const localized = localizeSchemaTitles(schema, 'en-US');

      expect(schema).toEqual(snapshot);
      expect(localized.title).toBe('Root Form');
      expect(localized.properties.name.title).toBe('Name');
      expect(localized.properties.noTitleFallback.title).toBe('');
      expect(localized.properties.itemsList.items.title).toBe('Line Item');
      expect(localized.properties.variant.oneOf[0].title).toBe('Option A');
      expect(localized.properties.variant.oneOf[1].title).toBe('方案B');
      expect(localized.properties.variant.anyOf[0].title).toBe('Any');
      expect(localized.properties.variant.allOf[0].title).toBe('All');
      expect(localized.$defs.shared.title).toBe('Shared Def');
      expect(localized.definitions.legacy.title).toBe('Legacy Def');

      // Handles top-level arrays and non-object properties gracefully
      expect(localizeSchemaTitles([{title: '项', 'x-title-localization': titleLoc('项', 'Item')}], 'en-US')).toEqual([
        {title: 'Item', 'x-title-localization': titleLoc('项', 'Item')},
      ]);
      expect(localizeSchemaTitles({properties: ['not-a-map']}, 'en-US')).toEqual({properties: ['not-a-map']});
    });
  });
});
