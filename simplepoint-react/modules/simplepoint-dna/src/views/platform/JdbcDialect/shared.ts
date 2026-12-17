import api from '@/api';

export const dialectBaseConfig = api['platform.dna-dialects'];

export type SourceType = 'CLASSPATH' | 'URL' | 'UPLOAD';

export type DialectDescriptor = {
  code: string;
  name: string;
  description?: string | null;
  version?: string | null;
  className?: string | null;
  sourceType: SourceType;
  sourceId?: string | null;
  sourceName?: string | null;
  sourceUrl?: string | null;
  localJarPath?: string | null;
  enabled?: boolean | null;
  lastLoadMessage?: string | null;
  loadedAt?: string | null;
  boundDriverCodes?: string[] | null;
  order?: number;
};

export type DialectSourceSummary = {
  id: string;
  name: string;
  sourceType: Exclude<SourceType, 'CLASSPATH'>;
  sourceUrl?: string | null;
  localJarPath?: string | null;
  enabled?: boolean | null;
  description?: string | null;
  loadedAt?: string | null;
  lastLoadMessage?: string | null;
  discoveredDialectCodes?: string[] | null;
};

export const sourceTypeColorMap: Record<SourceType, string> = {
  CLASSPATH: 'blue',
  URL: 'gold',
  UPLOAD: 'purple',
};
