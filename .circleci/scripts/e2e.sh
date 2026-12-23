#!/usr/bin/env bash
# CI helper for the Playwright e2e suite (e2e/). See e2e/README.md.
#
# usage:
#   e2e.sh nightly-image   print the published Horizon image for this checkout's release line
#   e2e.sh build-ui        build the SPA (ui/src/main/dist) inside the Playwright image
#   e2e.sh run             run the suite against the stack on localhost:18980
#   e2e.sh self-test       check nightly-image's choices (against a stub registry)
#
# E2E_IMAGE_REPO (default opennms/horizon) is the repository nightly-image looks in.
#
# build-ui and run use the official Playwright image matching e2e/package.json, which has
# Node and the browsers, so the CI machine needs only Docker.
set -euo pipefail

REPO="$(cd "$(dirname "$0")/../.." && pwd)"

die() {
  echo "e2e.sh: $*" >&2
  exit 1
}

IMAGE_REPO="${E2E_IMAGE_REPO:-opennms/horizon}"

# Returns 0 if the image is published, 1 if it is not; stops on any other lookup error
# (network, rate limit), which must never select a different backend.
published() {
  local err
  if err="$(docker manifest inspect "$1" 2>&1 >/dev/null)"; then
    return 0
  fi
  case "$err" in
    *"no such manifest"* | *"manifest unknown"*) return 1 ;;
    *) die "cannot look up $1: $err" ;;
  esac
}

# The backend a UI-only change is tested against must come from the same release line.
# develop publishes opennms/horizon:<POM version> with each build. Release lines don't publish
# snapshots, so X.Y.Z-SNAPSHOT (Z > 0) uses the line's previous release, X.Y.(Z-1).
# Anything else fails: another line's backend would pass or fail for the wrong reasons.
nightly_image_for() {
  local version="$1" image="$IMAGE_REPO:$1" previous
  if published "$image"; then
    echo "$image"
    return
  fi
  if [[ "$version" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)-SNAPSHOT$ ]] && [ "${BASH_REMATCH[3]}" -gt 0 ]; then
    previous="$IMAGE_REPO:${BASH_REMATCH[1]}.${BASH_REMATCH[2]}.$((BASH_REMATCH[3] - 1))"
    if published "$previous"; then
      echo "e2e.sh: $image is not published; using the previous release, $previous" >&2
      echo "$previous"
      return
    fi
  fi
  die "no published OpenNMS image for $version ($image) to test this UI change against"
}

playwright_image() {
  local version
  version="$(sed -n 's/.*"@playwright\/test": *"\([0-9.]*\)".*/\1/p' "$REPO/e2e/package.json")"
  [ -n "$version" ] || die "cannot read the @playwright/test version from e2e/package.json"
  echo "mcr.microsoft.com/playwright:v${version}-noble"
}

# The image's Node ships without corepack: install the pnpm version e2e/package.json names.
pnpm_version() {
  local version
  version="$(sed -n 's/.*"packageManager": *"pnpm@\([0-9.]*\)".*/\1/p' "$REPO/e2e/package.json")"
  [ -n "$version" ] || die "cannot read the pnpm version from e2e/package.json"
  echo "$version"
}

# Runs a shell command in the Playwright image, with the repository at /repo.
in_playwright() {
  docker run --rm --network host --ipc host \
    -e CI=true \
    -v "$REPO:/repo" \
    "$(playwright_image)" \
    bash -c "npm install --global --silent pnpm@$(pnpm_version) && $1"
}

case "${1:-}" in
  nightly-image)
    nightly_image_for "$("$REPO/.circleci/scripts/pom2version.sh" "$REPO/pom.xml")" ;;
  build-ui)
    in_playwright "cd /repo/ui && pnpm install --frozen-lockfile && pnpm build" ;;
  run)
    in_playwright "cd /repo/e2e && pnpm install --frozen-lockfile && E2E_BASE_URL=http://localhost:\${E2E_OPENNMS_PORT:-18980} pnpm exec playwright test" ;;
  self-test)
    # nightly-image's choices, against a stub registry: no network, and no dependence on
    # which tags the real one has today
    docker() {  # docker manifest inspect IMAGE
      case "$3" in
        opennms/horizon:38.0.0-SNAPSHOT | opennms/horizon:37.0.0) return 0 ;;
        broken/*) echo "Get https://registry/v2/: dial tcp: connection refused" >&2; return 1 ;;
        *) echo "no such manifest: $3" >&2; return 1 ;;
      esac
    }
    check() {
      local got
      got="$(nightly_image_for "$1")" || die "self-test: nightly_image_for $1 failed, expected $2"
      [ "$got" = "$2" ] || die "self-test: nightly_image_for $1 gave $got, expected $2"
    }
    check_fails() {  # version, expected error text
      local got err
      if got="$(nightly_image_for "$1" 2>"$TMP_ERR")"; then die "self-test: nightly_image_for $1 gave $got, expected a failure"; fi
      err="$(cat "$TMP_ERR")"
      [[ "$err" == *"$2"* ]] || die "self-test: nightly_image_for $1 failed with \"$err\", expected \"$2\""
    }
    TMP_ERR="$(mktemp)"; trap 'rm -f "$TMP_ERR"' EXIT
    check 38.0.0-SNAPSHOT opennms/horizon:38.0.0-SNAPSHOT        # develop publishes its version
    check 37.0.1-SNAPSHOT opennms/horizon:37.0.0                 # release line: previous release
    check_fails 37.0.0-E2E-NO-SUCH-TAG "no published OpenNMS image"
    check_fails 36.0.1-SNAPSHOT "no published OpenNMS image"     # no previous release either
    check_fails 38.0.0 "no published OpenNMS image"              # a release is never replaced
    check_fails 37.0.1 "no published OpenNMS image"              # ... by its previous release either
    IMAGE_REPO=broken/horizon
    check_fails 38.0.1-SNAPSHOT "cannot look up"                 # lookup errors never fall back
    echo ok ;;
  *)
    die "usage: e2e.sh nightly-image|build-ui|run|self-test" ;;
esac
