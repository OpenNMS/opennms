"""
Decides which Playwright e2e jobs (e2e/) a pipeline runs.

- "e2e": a full build ran, so test the Horizon image this pipeline built. Runs when the
  change can affect the Vue UI or the REST API it calls, always on build-publish
  (develop/release pushes), and when the last commit has the "e2e" keyword. The "e2e"
  workflow bundle builds that image itself, so the keyword also works on a UI-only pipeline.
- "e2e-ui": only ui/ or e2e/ changed (no Java build, so no image of our own): test the
  freshly built UI on the published nightly image.
"""

import re

# Changes under these paths can affect what the e2e tests see.
E2E_BACKEND_PREFIXES = (
    "ui/",
    "e2e/",
    "opennms-webapp/",
    "opennms-webapp-rest/",
    "opennms-web-api/",
    "opennms-container/core/",
)

# REST modules under features/: a directory named rest, *-rest or rest-*
# (features/config/rest/, features/ha-management/ha-rest/, features/rest-provider/).
E2E_BACKEND_FEATURES = re.compile(r"^features/(?:[^/]+/)*?(?:rest|[^/]+-rest|rest-[^/]+)/")


def _affects_e2e(path):
    return path.startswith(E2E_BACKEND_PREFIXES) or E2E_BACKEND_FEATURES.match(path) is not None


def e2e_components(changed_files, build_mappings, git_keywords):
    """Returns {"e2e": bool, "e2e-ui": bool} for the given changes and build mappings."""
    if build_mappings.get("experimental", False):
        return {"e2e": False, "e2e-ui": False}

    if "e2e" in git_keywords:
        return {"e2e": True, "e2e-ui": False}

    full_build = build_mappings.get("build-deploy", False) or build_mappings.get("build-publish", False)
    touches_e2e = any(_affects_e2e(f) for f in changed_files if f)

    return {
        "e2e": full_build and (build_mappings.get("build-publish", False) or touches_e2e),
        "e2e-ui": not full_build and build_mappings.get("ui", False),
    }
