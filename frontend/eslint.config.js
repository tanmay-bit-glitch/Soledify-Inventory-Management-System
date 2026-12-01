import base from '@eslint/js';
import tseslint from 'typescript-eslint';

export default tseslint.config(
  { ignores: ['dist/', 'playwright-report/', 'test-results/'] },
  { files: ['src/**/*.{ts,tsx}'], extends: [base.configs.recommended, ...tseslint.configs.recommended] },
);
