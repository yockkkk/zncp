import pluginVue from 'eslint-plugin-vue'
import vueConfigPrettier from '@vue/eslint-config-prettier'

export default [
  {
    ignores: [
      'dist/**',
      // 各里程碑并行构建时的临时产物目录（压缩后的 bundle 若被当作源码 lint
      // 会产生大量无意义的 prettier 告警，并把 lint 耗时从数秒推到数分钟）
      'dist-check-*/**',
      'node_modules/**',
      'src/styles/**',
      'mini-styles/**'
    ]
  },
  ...pluginVue.configs['flat/recommended'],
  vueConfigPrettier,
  {
    rules: {
      'vue/multi-word-component-names': 'off',
      'no-unused-vars': ['warn', { argsIgnorePattern: '^_', caughtErrorsIgnorePattern: '^_?' }]
    }
  }
]
