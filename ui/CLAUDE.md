# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

This file covers the `ui/` folder only — the Vue 3 SPA embedded within OpenNMS (a Java-based network monitoring platform). Run all commands below from the `ui/` directory.

## Hard Rules

- **Adhere to the linting and formatting rules in `ui/eslint.config.js`** (ESLint v10 flat config + `@stylistic`; there is no Prettier). Key conventions: single quotes, no semicolons, 2-space indent, no trailing commas, `1tbs` brace style, and `curly: all` — every control-flow block uses braces with line breaks, even single statements. Run `pnpm lint` before considering work done.
- **`.ts` files (but not `.vue` files) must start with the OpenNMS license header** — the `///`-style AGPLv3 comment block. Copy it verbatim from any existing `.ts` file (e.g. `src/services/axiosInstances.ts`).
- **Never import `primevue/*` in app code (`src/`) when an `Onms-` wrapper exists** — use `@opennms/onms-ui` instead. ESLint `no-restricted-imports` enforces the current list; only `packages/onms-ui/` itself and tests are exempt.

## Commands

Package manager is **pnpm** (enforced by a preinstall hook). Node 22.13+.

```bash
pnpm install              # after dependency changes
pnpm run build:all        # build BOTH apps (main SPA + menu); plain `build` is main-only
pnpm run build:dev:all    # both apps, non-minified for debugging
pnpm test                 # run all vitest unit tests
pnpm test tests/map.test.ts   # run a single test file
pnpm test:watch           # watch mode
pnpm lint                 # check lint/format
pnpm lint:fix             # auto-fix, but double-check the result
```

Type checking (`vue-tsc --noEmit`) runs as part of every build script; there is no separate typecheck script.

### Deploying to a local OpenNMS instance

`pnpm dev` serves the main SPA with hot reload at `http://localhost:3001/opennms/ui/` and proxies the rest of `/opennms` to a running instance (`VITE_DEV_PROXY_TARGET`, default `http://localhost:8980`); log in at `http://localhost:3001/opennms/`. The menu app has no dev server. To change it, or to test a production build, build, then copy assets into the running instance (paths below are relative to the repo root; `XX.X.X` is the current snapshot version under `target/`):

```bash
# Main SPA
cd target/opennms-XX.X.X-SNAPSHOT/jetty-webapps/opennms/ui
cp <repo-root>/ui/src/main/dist/assets/*.* assets
cp <repo-root>/ui/src/main/dist/index.html .

# Menu component
cd target/opennms-XX.X.X-SNAPSHOT/jetty-webapps/opennms/ui-components
cp <repo-root>/ui/src/menu/dist-menu/assets/*.* assets
cp <repo-root>/ui/src/menu/dist-menu/index.html .
```

Occasionally `rm assets/*.*` in the target directories to clear stale hashed files.

## Architecture

### Two Vite apps, one codebase

- **Main SPA** (`src/main/`, `vite.config.ts`) — full application served at `/opennms/ui`, built to `src/main/dist/`
- **Menu app** (`src/menu/`, `vite.config.menu.ts`) — embeds into legacy JSP/Vaadin pages at `/opennms/ui-components`, built to `src/menu/dist-menu/`
  - Its files are for logged-in users only (a plain 401 otherwise). `vite.config.anonymous.ts` (run by `build:menu`) also builds `assets/anonymous-pages.css` from the menu's global stylesheets (`onms-base`, `onms-theme`, `opennms-styles`). It is the one anonymous file, which `bootstrap.jsp` links on pages seen without login. A new global element style in those stylesheets reaches both.

Both share `src/components/`, `src/services/`, `src/stores/`, and `src/composables/` but have separate entry points and build configs. The Java `SpaRoutingFilter` serves `index.html` for non-asset URLs; routing uses `createWebHashHistory('/opennms/ui')`.

This is a pnpm workspace (`pnpm-workspace.yaml`): the app (`web`) plus `packages/onms-ui`.

### The seam layer: `@opennms/onms-ui` (`packages/onms-ui/`)

Owned `Onms-` components that wrap PrimeVue 4.x behind a stable, OpenNMS-controlled API so the underlying framework can be swapped without rewriting consumers. FeatherDS (`@featherds/*`) has been fully removed. Rules (see `packages/onms-ui/README.md`):

1. Direct `primevue/*` imports live only inside this package.
2. The public API is the declared props/slots/emits only. DOM attrs (`class`, `style`, `data-*`, `aria-*`) and native events fall through to the root element; anything else that falls through is unsupported.
3. `unsafePt` (maps to PrimeVue `pt`) is an escape hatch, not an API — every use should link a follow-up to promote it into a real prop.
4. No PrimeVue types or values in any public signature; exported types are defined in OpenNMS vocabulary in `packages/onms-ui/src/types.ts`.
5. Every new component ships with a contract test in `tests/onms-ui/` asserting prop mapping, emit forwarding, and slot forwarding.

The package covers most of the PrimeVue surface in use: buttons, form inputs (text, number, password, textarea, checkbox, radio, select, select button, toggle button, slider, color picker, multiselect, autocomplete, datepicker, toggle switch, search input, listbox), overlays (dialog, confirmation/message dialogs, drawer, popover, menu, tiered menu, context menu), data display (table + column, virtual scroller, card, panel, toggle panel, chip, tag, tabs family), plus `OnmsSpinner`, `OnmsToastHost` + `useOnmsToast`, and the `v-onms-tooltip` directive. The authoritative list is `packages/onms-ui/src/components/` and the ESLint `no-restricted-imports` entries in `eslint.config.js` — check there before importing anything from `primevue/*`. Exception: `SideMenu.vue` keeps a direct `primevue/tieredmenu` import (inline-disabled) because it drives the component's internals rather than its props.

### UI, theming, layout

- Icons: `OnmsIcon` wrapper + vendored SVG components, both in the seam package — `packages/onms-ui/src/icons/<category>/<Name>.vue`. Import via the subpath export, e.g. `import Delete from '@opennms/onms-ui/icons/action/Delete.vue'`. They are deliberately **not** exported from the package barrel (see `packages/onms-ui/README.md`, "Icons"): the barrel is assigned wholesale to `window.OnmsUI`, so a barrel export would force every icon into every bundle.
- Alarm severity: show it with `SeverityIcon` (`src/components/Common/SeverityIcon.vue`), a symbol from `icons/severity/` on a colored circle, so the symbol alone tells the severity. Its colors are the `--onms-severity-<key>-bg`/`-fg` tokens in `onms-theme.scss`; `src/lib/severity.ts` maps an OnmsSeverity name to its key (`none`, grey, for cleared and unknown; Indeterminate has its own blue look). Severity names, ranking, tag mapping and the CSS variable for a severity's colour live in `src/lib/severity.ts` (`severityColorVar`); canvas code reads a token's value with `readCssColor` (`src/lib/themeColors.ts`) and redraws on `useThemeVersion().themeVersion` (Topology's canvas instead keeps a `createSeverityColors` cache that its `appStore.theme` watcher clears before it repaints). A group of alarms becomes one severity through `rollUpSeverity` / `aggregateSeveritiesBy` (Cleared is skipped). For Leaflet views and grids, use the global classes in `src/styles/_severity-marks.scss` (`severity-edge--<key>` for a row edge, `severity-badge--<key>` for a filled badge) and, from `src/lib/mapMarkers.ts`, `createSeverityMarkerIcons` (one per map, so marker icons are reused and only the current markers' are kept) and `clusterBadgeIcon` for map markers; they are global because Leaflet's marker HTML is outside scoped component styles.
- Service status (from outages, not alarms): show it with `ServiceStatusIcon` (`src/components/Common/ServiceStatusIcon.vue`), never `SeverityIcon` or a severity's name. `src/lib/serviceStatus.ts` has the three statuses (`up`, `down`, `unknown`), each with its own symbol, and the severity colors each borrows (`SERVICE_STATUS_COLORS`: Normal's green, Critical's red, the grey of `none`), so a tint from those colors still matches.
- Layout: `OnmsAppLayout` (`src/components/Layout/OnmsAppLayout.vue`)
- Page header: every titled page renders `PageHeader` (`src/components/Layout/PageHeader.vue`): a slim trail plus the `h1` title, with help in the toolstrip. Page help goes through `providePageHelp` (in the page) / `usePageHelp` (in a tab, which passes `active`); `usePageHelp` must run in a child of the component that calls `providePageHelp`, since in that same component it registers nothing (it warns in dev); an editor shown in a tab or in place of a table starts with `EditorHeader` (Back above the form's `h2`); local help uses `HelpBadge` or `onms-local-help`. A short page description (a sentence or two) goes in the `subtitle` prop (or `#subtitle` slot), and a page that spaces its children with a flex gap passes `flush` rather than overriding `.page-header`'s margin from its own CSS. Pages sit at a 1.25rem inset, and any height calc that subtracts the header uses `var(--onms-page-header-height)`, never a literal: PageHeader measures itself and sets that variable on its parent (the page element), so only elements inside that page see the measured value.
- Back or breadcrumbs: a top-level page shows only its title. A page that is a form you leave when you are done (an editor or a create page, with no pages of its own below it) passes `back`, to the same place its Cancel and Save go; one more than a level deep adds the full trail as well (Back, a divider, then the trail ending in the page itself). Every other page below the top level passes `crumbs` and no Back: pages you browse, and pages with child pages of their own, whose trail their children's trails repeat (Node Details, a threshold group or package, an event source).
- Theming: owned `--onms-*` tokens (`src/styles/onms-theme.scss`, `_onms-tokens.scss`) layered over PrimeVue's `--p-*` tokens; light/dark via `.open-light`/`.open-dark` class on `<html>`/`<body>` (PrimeVue `darkModeSelector`)
- Typography: owned mixins in `src/styles/_onms-typography.scss` (CSS classes `.headline3`, `.headline4`, `.subtitle1`)
- Custom elements (e.g. `<rapi-doc>`) must be registered in `vite.config.ts` under `vue.template.compilerOptions.isCustomElement`

### Components: `<script setup>` only

All components use Composition API with `<script setup lang="ts">`, typed `defineProps<{...}>()` and `defineEmits<{...}>()`.

### Tooltips

Use the `tooltip` prop on `OnmsIconButton` rather than `v-onms-tooltip` on the
component; the directive stays for other hosts (plain elements, `OnmsIcon`,
`OnmsChip`) and for positioning modifiers like `v-onms-tooltip.top`. See
"OnmsTooltip" in `packages/onms-ui/README.md` for why that directive is a
wrapper and not a bare re-export.

### Form fields: `FormField` wrapper

Form inputs are wrapped in `FormField` (`src/components/Common/FormField.vue`), which renders a top-aligned bold label plus error/hint text and wires up `aria-describedby`. Pass `label`, `for` (matching the control's `id`), and optional `required`/`error`/`hint`. Do not use PrimeVue `FloatLabel`/`IftaLabel` — the top-label pattern replaced them.

### State: Pinia setup stores

Stores in `src/stores/` use the setup-store pattern (a function returning refs and actions), not the Options API.

### Service layer

Services in `src/services/` use pre-configured axios instances from `services/axiosInstances.ts`:
- `v2` — OpenNMS REST API v2 (`/opennms/api/v2`)
- `rest` — legacy REST API (`/opennms/rest`)
- `restFile` — multipart file uploads

Each service exports individual functions; all are aggregated into the default export of `services/index.ts` — add new service methods there too.

### UI feedback: components only, never services or stores

Keep `useSpinner` / `useSnackbar` out of services and Pinia stores. Services make the API call and return a result, and stores pass results through. The component that started the user action decides what to show.

- **Return results, not UI.** Reads return `ValidationResultWithPayload<T>` (`src/types/validation.ts`) so a failed load is distinguishable from an empty one. A mutation whose failure reason comes from the server returns a `ValidationResult` carrying that message. Other mutations can return a plain `boolean` and let the caller word the message. A store that refreshes a list after a successful mutation reports a failed refresh in the result's `errors`.
- **Show feedback with `useActionFeedback`** (`src/composables/useActionFeedback.ts`). `withSpinner(action)` wraps a whole user action once: the spinner is a single on/off flag rather than a counter, so don't wrap each request inside the action. `report(result, successMsg?)` shows the failure message, or the success message followed by any follow-up `errors`, and returns `result.success`. Every error snackbar must set `error: true`; `report` and `showError` do that for you.
- **Check `.success`, not truthiness.** Once a call returns a result object, `if (await store.save(...))` is always true, and the type-checker won't flag it.

`notificationConfigService` / `notificationConfigStore`, `notificationService` / `notificationsStore`, `userAdminService` / `userAdminStore` and `groupAdminService` / `groupAdminStore` follow this pattern (their writes return an `AdminWriteResult`, a `ValidationResult` plus a `stale` flag for a 412, and the components report them with `useAdminWriteFeedback().reportWrite`); no service or store shows spinners or snackbars, and an ESLint `no-restricted-imports` rule for `src/services/**` and `src/stores/**` in `eslint.config.js` enforces it. The same `no-restricted-imports` rule also keeps `src/services`, `src/stores`, `src/lib`, `src/types` and `src/composables` from importing anything under `components/` (move the helper to `lib/` or `types/`); the only exception is `stores/dashboardStore.ts` → `components/Dashboard/registry.ts`, the panel registry, allowed by an inline `eslint-disable-next-line` on that one import. The rule doesn't see a dynamic `import()`.

### Imports

There are no auto-imports: nothing configures `unplugin-auto-import` or `unplugin-vue-components`. Import everything explicitly, including Vue (`import { computed, ref } from 'vue'`), Vue Router (`useRouter`), VueUse (`import { useDebounceFn } from '@vueuse/core'`), and components. Custom composables from `src/composables/` are default exports (e.g. `import useSnackbar from '@/composables/useSnackbar'`). Composables share global state via module-level refs.

For small utilities, use plain TypeScript, VueUse, or the helpers in `src/lib/` (e.g. `compareBy`/`compareValues` in `sorting.ts`, `cloneState`/`shallowEqual` in `utils.ts`). Don't add a general utility library such as lodash.

### Role-based access control

Routes and UI elements check roles via the `useRole` composable (`adminRole`, `filesystemEditorRole`, `rolesAreLoaded`, ...); route guards use `beforeEnter` and show a snackbar on denial. Debug role issues via `useAuthStore().whoAmI.roles`.

### Testing

Vitest + Happy-DOM + `@vue/test-utils` + `@pinia/testing`. Tests live in `tests/`, mirroring the `src/` structure. Mount components with `createTestingPinia({ stubActions: false })` and stub `router-link` (`stubs: { RouterLink: RouterLinkStub }`); prefer `data-test` attributes for element selection.

**Tests should run silently: a passing test should print nothing to stdout or stderr.** Only Vue warnings are enforced (below); keep other output to rare, deliberate cases.

- `tests/setup.ts` (Vitest `setupFiles`) fails any test that triggers a `[Vue warn]` or `[Vue Router warn]`. Fix the cause, don't silence it: register or stub the component, pass a prop of the declared type (including `null` vs `undefined` in store mocks), emit declared event names (`optionSelect`, not `option-select`), and run composables that use `onScopeDispose` inside an `effectScope()`. A component calling `onBeforeRouteLeave`/`onBeforeRouteUpdate` mounted outside a `<router-view>` needs `provide: { [matchedRouteKey as symbol]: computed(() => router.currentRoute.value.matched[0]) }`.
- `tests/setup.ts` also registers `v-onms-tooltip` for every mount, as the app does; don't register it per test. Override it only when the test asserts what the tooltip receives, with a stub that records `binding.value` (see `UsersTable.test.ts`).
- When the code under test is expected to log (a failure path), spy on it in that test, not in a `beforeEach` that mutes the whole file, and assert it: `const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {})` … `expect(consoleError).toHaveBeenCalled()`, with `afterEach(() => { vi.restoreAllMocks() })` in the file, so a failed assertion can't leave the console muted. For an expected `console.warn` from app code, use `muteAppWarnings()` from `tests/vueWarnings.ts`, not `mockImplementation`: a bare mock replaces the setup file's wrapper and turns the Vue-warning check off for that test.
- Vitest 4.1+ detects when an AI agent runs it and hides console output from passing tests, so a plain `pnpm test` looks quiet even when it isn't. Check with `pnpm test --reporter=default --silent=false`.

### End-to-end tests

Playwright tests for these pages live in `/e2e`, outside this workspace; see `e2e/README.md`. They run in a real browser against a real OpenNMS in Docker, so they catch what Vitest can't: routing, PrimeVue behaviour in a browser, and the contract with the REST API. Test a component's logic and states in Vitest; add an e2e test when the behaviour depends on the browser or the backend. Both find elements by the same `data-test` attributes, so keep them stable.

### Key directories

- `src/components/` — reusable components (organized by feature)
  - `src/components/Nodes/` has one subfolder per page (`NodeDetails/`, `NodeList/`; later `Availability/`, `IpInterfaces/`, `SnmpInterfaces/`). A file goes in a page folder only when that page is its only user; files used by more than one page (or by `nodeStore`, which the Map also uses) stay in the `Nodes/` root. The root and each page folder have their own `hooks/`. Imports within a folder are relative; imports across folders use `@/components/Nodes/...`.
- `src/containers/` — top-level page components (route targets)
- `src/composables/` — shared reactive logic
- `src/stores/` — Pinia stores
- `src/services/` — backend API layer
- `src/types/` — TypeScript type definitions
- `packages/onms-ui/` — the seam-layer package
- `tests/` — vitest unit tests

### Environment configuration

`.env` files resolve relative to `src/main/` (Vite `envDir`). Use `import.meta.env.VITE_*` in source — do not use `process.env`. Main variables: `VITE_BASE_V2_URL`, `VITE_BASE_REST_URL`, `VITE_BASE_URL` (default `http://localhost:8980`), `VITE_APP_LOGO_NAME` (product logo component aliased in `vite.config.ts`), `VITE_MENU_APP_MOUNT_ID`.
