# OpenNMS e2e tests

End-to-end tests for the Vue UI (`ui/`), written with [Playwright](https://playwright.dev/). They drive a real browser against a real OpenNMS that runs in Docker, with a throwaway database. JSP and Vaadin pages stay with the Java smoke tests (`smoke-test/`).

## Quick start

You need Docker, Node 22.13 or later and pnpm 10. Run everything from this directory.

```bash
pnpm install
pnpm exec playwright install chromium
pnpm stack:up       # OpenNMS on http://localhost:18980/opennms/ (admin/admin); leave it running
pnpm test
```

`pnpm stack:down` removes the stack. Postgres keeps its data only in memory, so nothing is left behind.

## What a run tests

| Mode | How | UI under test |
|---|---|---|
| **dev** (default) | `pnpm test` | Your current `ui/` source. Playwright starts the Vite dev server on port 3011, proxied to the stack, so you can edit Vue code and rerun without building anything. |
| **built** | `E2E_BASE_URL=http://localhost:18980 pnpm test` | The UI the stack serves: the one in the image, or the one from `--ui-dist`. CI uses this mode. |

Dev mode uses its own port (3011) so it never picks up a `pnpm dev` you already have running on 3001 against another OpenNMS. It needs `ui/` installed (`cd ../ui && pnpm install`).

The menu that JSP pages load (`ui/src/menu`) has no dev server; test changes to it in built mode with `--ui-dist`, or with an image.

## Choosing the OpenNMS image

`pnpm stack:up` takes the same options as `scripts/stack.sh up` (`pnpm stack:up --help`):

| Option | Image | Use it when |
|---|---|---|
| *(none)* | `opennms/horizon:bleeding`, the nightly `develop` build | You changed only Vue code |
| `--image IMAGE` | Any published image, e.g. `opennms/horizon:38.0.0-SNAPSHOT` | You need a specific version |
| `--oci FILE` | An image archive, e.g. `horizon-linux-amd64.oci` from a CircleCI build's artifacts | Testing against a specific CI build, then iterating on Vue code against it |
| `--local [TARBALL]` | Built from your local build's `opennms-full-assembly/target/*-core.tar.gz` (about a minute; no second Maven build) | You changed Java code and built it locally |
| `--ui-dist DIR` | Adds to any of the above: serves the SPA from `DIR`, e.g. `../ui/src/main/dist` after `pnpm build` | Testing a production build of the UI |

Published images are pulled for `linux/amd64`, the only variant OpenNMS keeps current. On Apple silicon Docker Desktop runs them under emulation, so the first start takes about three minutes. Images from `--local` and `--oci` run natively. Switching to a different image starts the stack with a fresh database.

`pnpm stack:status` and `pnpm stack:logs -f` show what OpenNMS is doing.

## Running tests

```bash
pnpm test node-list                  # one file (plus the login step it depends on)
pnpm test -g "only the matching"     # tests whose title matches
pnpm test:ui                         # Playwright UI mode: pick tests, watch them, time-travel
pnpm test --debug node-list          # step through with the inspector
pnpm report                          # open the HTML report of the last run
```

A failed test keeps a trace: open it from the report, or with `pnpm exec playwright show-trace test-results/<test>/trace.zip`.

If OpenNMS isn't running, the run stops within seconds and tells you to run `pnpm stack:up`.

## Writing tests

- Put tests under `tests/`, one folder per Vue page or feature (`tests/nodes/`, ...).
- Import `test` and `expect` from `support/fixtures`, not from `@playwright/test`: tests start already logged in, and get `api`, a REST client for the stack.
- Create the data a test needs through the REST API (helpers in `support/api.ts`, e.g. `createNode`), never with SQL.
- Tests run in parallel against one long-lived stack. Give everything you create a name from `uniqueName()`, and assert on your own data, never on totals or on what other tests left behind.
- Prefer role and label locators (`getByRole`, `getByPlaceholder`). The UI's `data-test` attributes, which the Vitest suite also uses, work with `getByTestId`.
- Assert something that would fail if the feature broke, and check that it does. Watch for pages that show a full list before your filter applies.
- `pnpm lint` and `pnpm typecheck` must pass. Same style as `ui/`: single quotes, no semicolons, and the license header on every `.ts` file.

Settings (environment variables):

| Variable | Default | Meaning |
|---|---|---|
| `E2E_BASE_URL` | unset (dev mode) | Where the browser goes; setting it selects built mode |
| `E2E_OPENNMS_PORT` | `18980` | Port of the stack |
| `E2E_USERNAME` / `E2E_PASSWORD` | `admin` / `admin` | Login for the browser and the REST client |
| `OPENNMS_IMAGE` | `opennms/horizon:bleeding` | Default image for `stack:up` |
| `E2E_IMAGE_PLATFORM` | `linux/amd64` | Platform to pull published images for |

## CI

CircleCI runs the suite in built mode, inside the official Playwright Docker image (`.circleci/scripts/e2e.sh`), and only when a change can affect it:

| Job | Runs when | OpenNMS | UI |
|---|---|---|---|
| `e2e-test` | A full build runs and the change touches `ui/`, `e2e/` or the REST/webapp modules; on every `develop`/release push | The image this pipeline built | The one in that image |
| `e2e-test-ui` | Only `ui/` and/or `e2e/` changed (no Java build) | The published image for the branch's version, else `bleeding` | Built from the change |

Add `!e2e` to a commit message to run `e2e-test` on a full build anyway. Each job keeps the HTML report, traces of failed tests and the OpenNMS log as artifacts. `build-ui` lints and type-checks this directory.

## Troubleshooting

- **Port 18980 or 3011 is in use:** set `E2E_OPENNMS_PORT`, or stop what is using 3011.
- **Login fails on a fresh stack:** a new install shows a "change your admin password" page once; the login step skips it. If you changed the password, set `E2E_PASSWORD`.
- **The stack won't start:** `pnpm stack:logs`. If Docker is out of disk space, `docker system prune`; a full Docker disk can corrupt images, which then need pulling again.
- **`--local` says the install path is still baked in:** a new kind of file holds the build's install path; the script lists the files. Fix the script, or use an `.oci` from a CI build instead.
