import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {defineConfig} from 'vitest/config';

const root = path.dirname(fileURLToPath(import.meta.url));

export default defineConfig({
  resolve: {
    alias: [
      {find: /^@simplepoint\/shared\/(.*)$/, replacement: path.join(root, 'libs/shared/$1')},
      {find: /^@simplepoint\/shared$/, replacement: path.join(root, 'libs/shared')},
      {find: /^@simplepoint\/components\/(.*)$/, replacement: path.join(root, 'libs/components/$1')},
      {find: /^@simplepoint\/components$/, replacement: path.join(root, 'libs/components')},
      {find: /^@simplepoint\/calculation-editor$/, replacement: path.join(root, 'libs/calculation-editor/src/index.tsx')},
      {find: /^@simplepoint\/calculation-editor\/(.*)$/, replacement: path.join(root, 'libs/calculation-editor/src/$1')},
      {find: /^@simplepoint\/calculation$/, replacement: path.join(root, 'libs/calculation/src/index.ts')},
      {find: /^@simplepoint\/calculation\/(.*)$/, replacement: path.join(root, 'libs/calculation/src/$1')},
    ],
  },
  test: {
    environment: 'happy-dom',
    globals: false,
    setupFiles: ['./vitest.setup.ts'],
    include: [
      'libs/**/*.test.{ts,tsx}',
      'modules/**/*.test.{ts,tsx}',
    ],
    exclude: [
      '**/node_modules/**',
      '**/dist/**',
      '**/.mf/**',
      '**/@mf-types/**',
      '**/.test-dist/**',
      'modules/mocks/**',
    ],
    coverage: {
      provider: 'v8',
      reportsDirectory: './coverage',
      reporter: ['text-summary', 'json', 'json-summary'],
      include: [
        'libs/shared/**/*.{ts,tsx}',
        'libs/components/**/*.{ts,tsx}',
      ],
      exclude: [
        '**/*.test.*',
        '**/*.spec.*',
        '**/*.d.ts',
        '**/types/**',
        '**/generated/**',
        '**/__tests__/**',
      ],
    },
  },
});
