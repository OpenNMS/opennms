import { includeIgnoreFile } from '@eslint/compat'
import eslint from '@eslint/js'
import stylistic from '@stylistic/eslint-plugin'
import globals from 'globals'
import { fileURLToPath } from 'url'
import path from 'path'
import pluginVue from 'eslint-plugin-vue'
import tseslint from 'typescript-eslint'

const UI_FEEDBACK_MESSAGE = 'UI feedback belongs in components; return a result instead (see ui/CLAUDE.md "UI feedback").'

const LAYERING_MESSAGE = 'services, stores, lib and composables must not import from components/ — move the helper to lib/ or types/.'

const PRIMEVUE_WRAPPER_PATHS = [
  { name: 'primevue/autocomplete', message: 'Use OnmsAutoComplete from @opennms/onms-ui.' },
  { name: 'primevue/button', message: 'Use OnmsButton / OnmsIconButton from @opennms/onms-ui.' },
  { name: 'primevue/card', message: 'Use OnmsCard from @opennms/onms-ui.' },
  { name: 'primevue/checkbox', message: 'Use OnmsCheckbox from @opennms/onms-ui.' },
  { name: 'primevue/chip', message: 'Use OnmsChip from @opennms/onms-ui.' },
  { name: 'primevue/colorpicker', message: 'Use OnmsColorPicker from @opennms/onms-ui.' },
  { name: 'primevue/column', message: 'Use OnmsColumn from @opennms/onms-ui.' },
  { name: 'primevue/confirmdialog', message: 'Use OnmsConfirmationDialog from @opennms/onms-ui.' },
  { name: 'primevue/contextmenu', message: 'Use OnmsContextMenu from @opennms/onms-ui.' },
  { name: 'primevue/datatable', message: 'Use OnmsTable from @opennms/onms-ui.' },
  { name: 'primevue/datepicker', message: 'Use OnmsDatePicker from @opennms/onms-ui.' },
  { name: 'primevue/dialog', message: 'Use OnmsDialog from @opennms/onms-ui.' },
  { name: 'primevue/drawer', message: 'Use OnmsDrawer from @opennms/onms-ui.' },
  { name: 'primevue/iconfield', message: 'Use OnmsSearchInput from @opennms/onms-ui.' },
  { name: 'primevue/inputicon', message: 'Use OnmsSearchInput from @opennms/onms-ui.' },
  { name: 'primevue/inputnumber', message: 'Use OnmsInputNumber from @opennms/onms-ui.' },
  { name: 'primevue/inputtext', message: 'Use OnmsInputText from @opennms/onms-ui.' },
  { name: 'primevue/listbox', message: 'Use OnmsListbox from @opennms/onms-ui.' },
  { name: 'primevue/menu', message: 'Use OnmsMenu from @opennms/onms-ui.' },
  { name: 'primevue/menuitem', message: 'Use the OnmsMenuItem type from @opennms/onms-ui.' },
  { name: 'primevue/paginator', message: 'Use OnmsPaginator from @opennms/onms-ui (or OnmsTable\'s built-in paginator).' },
  { name: 'primevue/menubar', message: 'Use OnmsMenubar from @opennms/onms-ui.' },
  { name: 'primevue/multiselect', message: 'Use OnmsMultiSelect from @opennms/onms-ui.' },
  { name: 'primevue/panel', message: 'Use OnmsPanel from @opennms/onms-ui.' },
  { name: 'primevue/password', message: 'Use OnmsPassword from @opennms/onms-ui.' },
  { name: 'primevue/popover', message: 'Use OnmsPopover from @opennms/onms-ui.' },
  { name: 'primevue/progressspinner', message: 'Use OnmsSpinner from @opennms/onms-ui.' },
  { name: 'primevue/radiobutton', message: 'Use OnmsRadioButton from @opennms/onms-ui.' },
  { name: 'primevue/select', message: 'Use OnmsSelect from @opennms/onms-ui.' },
  { name: 'primevue/selectbutton', message: 'Use OnmsSelectButton from @opennms/onms-ui.' },
  { name: 'primevue/slider', message: 'Use OnmsSlider from @opennms/onms-ui.' },
  { name: 'primevue/tab', message: 'Use OnmsTab from @opennms/onms-ui.' },
  { name: 'primevue/tablist', message: 'Use OnmsTabList from @opennms/onms-ui.' },
  { name: 'primevue/tabpanel', message: 'Use OnmsTabPanel from @opennms/onms-ui.' },
  { name: 'primevue/tabpanels', message: 'Use OnmsTabPanels from @opennms/onms-ui.' },
  { name: 'primevue/tabs', message: 'Use OnmsTabs from @opennms/onms-ui.' },
  { name: 'primevue/tag', message: 'Use OnmsTag from @opennms/onms-ui.' },
  { name: 'primevue/textarea', message: 'Use OnmsTextarea from @opennms/onms-ui.' },
  { name: 'primevue/tieredmenu', message: 'Use OnmsTieredMenu from @opennms/onms-ui. SideMenu.vue drives TieredMenu internals directly and stays inline-disabled.' },
  { name: 'primevue/toast', message: 'Use OnmsToastHost / useOnmsToast from @opennms/onms-ui.' },
  { name: 'primevue/toasteventbus', message: 'Use useOnmsToast from @opennms/onms-ui.' },
  { name: 'primevue/togglebutton', message: 'Use OnmsToggleButton from @opennms/onms-ui.' },
  { name: 'primevue/toggleswitch', message: 'Use OnmsToggleSwitch from @opennms/onms-ui.' },
  { name: 'primevue/tooltip', message: 'Use the OnmsTooltip directive from @opennms/onms-ui, registered as v-onms-tooltip.' },
  { name: 'primevue/useconfirm', message: 'Use OnmsConfirmationDialog from @opennms/onms-ui — confirmation is prop-driven, not a service.' },
  { name: 'primevue/usetoast', message: 'Use useOnmsToast from @opennms/onms-ui.' },
  { name: 'primevue/virtualscroller', message: 'Use OnmsVirtualScroller from @opennms/onms-ui.' }
]

const UI_FEEDBACK_PATHS = [
  { name: '@/composables/useSpinner', message: UI_FEEDBACK_MESSAGE },
  { name: '@/composables/useSnackbar', message: UI_FEEDBACK_MESSAGE },
  { name: '@/composables/useActionFeedback', message: UI_FEEDBACK_MESSAGE },
  { name: '@/composables/useAdminWriteFeedback', message: UI_FEEDBACK_MESSAGE },
  { name: '@opennms/onms-ui', importNames: ['useOnmsToast'], message: UI_FEEDBACK_MESSAGE }
]

const UI_FEEDBACK_PATTERN = {
  group: ['**/composables/useSpinner', '**/composables/useSnackbar', '**/composables/useActionFeedback', '**/composables/useAdminWriteFeedback'],
  message: UI_FEEDBACK_MESSAGE
}

// gitignore-style globs: * stops at /, so ** is needed to match nested paths
const LAYERING_PATTERN = { group: ['@/components/**', '**/components/**'], message: LAYERING_MESSAGE }

const __filename = fileURLToPath(import.meta.url)
const __dirname = path.dirname(__filename)

export default tseslint.config(
  // Replaces --ignore-path ../.gitignore on the CLI
  includeIgnoreFile(path.resolve(__dirname, '../.gitignore')),
  { ignores: ['dist/**', 'src/main/dist/**', 'src/menu/dist-menu/**', 'packages/onms-ui-example-plugin/dist/**', '**/*.d.ts', 'scripts/**'] },

  // Base recommended rule sets
  eslint.configs.recommended,
  ...tseslint.configs.recommended,
  ...pluginVue.configs['flat/essential'],

  // Tell vue-eslint-parser (loaded by eslint-plugin-vue) to use @typescript-eslint/parser
  // for the <script> block inside .vue files
  {
    files: ['**/*.vue'],
    languageOptions: {
      parserOptions: {
        parser: tseslint.parser,
        ecmaVersion: 'latest',
        sourceType: 'module',
      },
    },
  },

  // Shared rules for .ts and .vue files
  {
    files: ['**/*.ts', '**/*.vue'],
    plugins: {
      '@stylistic': stylistic,
    },
    languageOptions: {
      globals: {
        ...globals.browser,
        ...globals.es2025,
        // Vue 3 <script setup> macros
        defineProps: 'readonly',
        defineEmits: 'readonly',
        defineExpose: 'readonly',
        withDefaults: 'readonly',
      },
    },
    rules: {
      // ── Stylistic formatting (replaces Prettier) ──────────────────────────
      '@stylistic/arrow-parens': ['error', 'as-needed', { requireForBlockBody: true }],
      '@stylistic/block-spacing': ['error', 'always'],
      '@stylistic/brace-style': ['error', '1tbs'],
      '@stylistic/comma-dangle': ['error', 'never'],
      '@stylistic/comma-spacing': ['error', { before: false, after: true }],
      '@stylistic/eol-last': ['error', 'always'],
      '@stylistic/indent': ['error', 2, { SwitchCase: 1 }],
      '@stylistic/keyword-spacing': ['error', { after: true, before: true }],
      '@stylistic/no-multiple-empty-lines': ['error', { max: 2, maxEOF: 0 }],
      '@stylistic/no-trailing-spaces': ['error'],
      '@stylistic/object-curly-spacing': ['error', 'always', { objectsInObjects: false, emptyObjects: 'never' }],
      '@stylistic/quotes': ['error', 'single'],
      '@stylistic/semi': ['error', 'never'],
      '@stylistic/space-before-blocks': ['error', 'always'],
      '@stylistic/space-before-function-paren': ['error', { anonymous: 'always', named: 'never', asyncArrow: 'always', catch: 'always' }],

      // ── Vue ───────────────────────────────────────────────────────────────
      'vue/html-quotes': ['error', 'double', { avoidEscape: false }],
      'vue/multi-word-component-names': 'off',

      // ── TypeScript ────────────────────────────────────────────────────────
      '@typescript-eslint/no-explicit-any': 'off',
      '@typescript-eslint/no-unused-vars': ['error', {
        varsIgnorePattern: '^_',
        argsIgnorePattern: '^_',
        caughtErrorsIgnorePattern: '^_'
      }],

      // ── General ───────────────────────────────────────────────────────────
      curly: ['error', 'all'],
    },
  },

  // ── Node build/CI scripts ─────────────────────────────────────────────────
  // e.g. packages/onms-ui-example-plugin/scripts/verify-dist.mjs — these run
  // under Node, not the browser. (Top-level scripts/** stays ignored above.)
  {
    files: ['**/scripts/**/*.mjs'],
    languageOptions: {
      globals: {
        ...globals.node,
        ...globals.es2025,
      },
    },
  },

  // ── Seam layer ────────────────────────────────────────────────────────────
  // Direct PrimeVue imports are banned in app code once an Onms- wrapper
  // exists. The @opennms/onms-ui package itself (packages/onms-ui) and tests
  // are exempt. Entries are appended as each wrapper lands.
  {
    files: ['src/**/*.ts', 'src/**/*.vue'],
    rules: {
      'no-restricted-imports': ['error', {
        paths: PRIMEVUE_WRAPPER_PATHS
      }]
    }
  },

  // ── UI feedback seam and layering ─────────────────────────────────────────
  // Services and stores return results; the component that started the user
  // action decides what to show. Services, stores, lib and composables must not
  // import from components/ (move the helper to lib/ or types/). A flat-config
  // rule's options are replaced per matching file, so each block below repeats
  // the PrimeVue wrapper paths. For the same reason, a later block that sets
  // no-restricted-imports for any of these files replaces these options: it must
  // spread them in again, or the guard silently drops.
  // Composables are not under the feedback ban: useActionFeedback and
  // useAdminWriteFeedback legitimately import useSnackbar/useSpinner.
  {
    files: ['src/services/**/*.ts', 'src/stores/**/*.ts'],
    rules: {
      'no-restricted-imports': ['error', {
        paths: [...PRIMEVUE_WRAPPER_PATHS, ...UI_FEEDBACK_PATHS],
        patterns: [UI_FEEDBACK_PATTERN, LAYERING_PATTERN]
      }]
    }
  },
  {
    files: ['src/lib/**/*.ts', 'src/composables/**/*.ts'],
    rules: {
      'no-restricted-imports': ['error', {
        paths: PRIMEVUE_WRAPPER_PATHS,
        patterns: [LAYERING_PATTERN]
      }]
    }
  },
  // The dashboard store resolves panel definitions through the panel registry in
  // components/Dashboard/registry.ts: the one documented layering exception.
  {
    files: ['src/stores/dashboardStore.ts'],
    rules: {
      'no-restricted-imports': ['error', {
        paths: [...PRIMEVUE_WRAPPER_PATHS, ...UI_FEEDBACK_PATHS],
        patterns: [UI_FEEDBACK_PATTERN]
      }]
    }
  },

  // ── Plugin contract ───────────────────────────────────────────────────────
  // Plugins compile against the host's window globals (vue, pinia,
  // vue-router, @opennms/onms-ui). PrimeVue is not one of them, so ANY
  // primevue import in a plugin either bloats the bundle or breaks at
  // runtime — blanket ban, unlike the per-wrapper list above.
  {
    files: ['packages/onms-ui-example-plugin/src/**/*.ts', 'packages/onms-ui-example-plugin/src/**/*.vue'],
    rules: {
      'no-restricted-imports': ['error', {
        patterns: [
          // primevue/**, not primevue/*: these are gitignore-style globs
          // where * stops at /, and the intent is ANY primevue subpath
          { group: ['primevue', 'primevue/**'], message: 'Plugins must use @opennms/onms-ui — PrimeVue is not part of the host plugin contract.' }
        ]
      }]
    }
  }
)
