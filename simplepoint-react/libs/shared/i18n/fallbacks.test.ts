import {describe, expect, it} from 'vitest';
import {resolveClientI18nFallback} from './fallbacks.ts';

describe('resolveClientI18nFallback', () => {
  it('returns fallback labels for known DNA driver and data source keys', () => {
    expect(resolveClientI18nFallback('dna.drivers.entity.title')).toBe('JDBC驱动定义');
    expect(resolveClientI18nFallback('dna.drivers.button.download')).toBe('下载驱动');
    expect(resolveClientI18nFallback('dna.drivers.button.upload')).toBe('上传驱动');
    expect(resolveClientI18nFallback('dna.dataSources.entity.title')).toBe('JDBC数据源定义');
    expect(resolveClientI18nFallback('dna.dataSources.title.jdbcUrl')).toBe('JDBC连接串');
    expect(resolveClientI18nFallback('dna.dataSources.button.connect')).toBe('测试连接');
  });

  it('returns undefined for unregistered translation keys', () => {
    expect(resolveClientI18nFallback('')).toBeUndefined();
    expect(resolveClientI18nFallback('dna.unknown.key')).toBeUndefined();
    expect(resolveClientI18nFallback('common.save')).toBeUndefined();
  });
});
