#!/usr/bin/env bash
# Start, stop and inspect the throwaway OpenNMS stack the e2e tests run against.
#
# usage:
#   stack.sh up [--image IMAGE [--no-pull] | --oci FILE | --local [TARBALL]] [--ui-dist DIR]
#   stack.sh down
#   stack.sh status
#   stack.sh logs [docker compose logs options, e.g. -f]
#
# Image (default: $OPENNMS_IMAGE, else opennms/horizon:bleeding):
#   --image IMAGE      any registry image, e.g. opennms/horizon:38.0.0-SNAPSHOT; pulled for
#                      $E2E_IMAGE_PLATFORM (default linux/amd64, the only current variant)
#   --no-pull          use IMAGE as it is here, e.g. one CI loaded from this pipeline's build
#   --oci FILE         an image archive, e.g. horizon-linux-amd64.oci from a CircleCI build
#   --local [TARBALL]  build opennms/horizon:e2e-local from your local build (image-from-local.sh)
# UI:
#   --ui-dist DIR      serve this SPA build (a directory with index.html, e.g. ../ui/src/main/dist)
#                      instead of the one in the image
#
# Horizon listens on http://localhost:${E2E_OPENNMS_PORT:-18980}/opennms/ (admin/admin).
set -euo pipefail

E2E_DIR="$(cd "$(dirname "$0")/.." && pwd)"
PROJECT="opennms-e2e"
export E2E_OPENNMS_PORT="${E2E_OPENNMS_PORT:-18980}"
E2E_IMAGE_PLATFORM="${E2E_IMAGE_PLATFORM:-linux/amd64}"

usage() {
  sed -n '2,/^set -euo/p' "$0" | sed -e '$d' -e 's/^# \{0,1\}//'
  exit "${1:-0}"
}

die() {
  echo "stack.sh: $*" >&2
  exit 1
}

compose() {
  docker compose --project-name "$PROJECT" --project-directory "$E2E_DIR" "${COMPOSE_FILES[@]}" "$@"
}

COMPOSE_FILES=(-f "$E2E_DIR/docker-compose.yml")

# Prints the name (or, for an untagged archive, the id) of the image in FILE.
load_oci() {
  local file="$1" out ref
  [ -f "$file" ] || die "no such image archive: $file"
  out="$(docker image load -i "$file")" || die "docker image load failed for $file"
  echo "$out" >&2
  ref="$(echo "$out" | sed -n 's/^Loaded image: //p' | head -1)"
  [ -n "$ref" ] || ref="$(echo "$out" | sed -n 's/^Loaded image ID: //p' | head -1)"
  [ -n "$ref" ] || die "could not tell which image $file contains"
  echo "$ref"
}

up() {
  local image="${OPENNMS_IMAGE:-opennms/horizon:bleeding}" ui_dist="" pull=true
  while [ $# -gt 0 ]; do
    case "$1" in
      --image)
        [ $# -ge 2 ] || die "--image needs an image name"
        image="$2"; shift 2 ;;
      --oci)
        [ $# -ge 2 ] || die "--oci needs a file"
        image="oci:$2"; shift 2 ;;
      --local)
        if [ $# -ge 2 ] && [ "${2#--}" = "$2" ]; then
          image="local:$2"; shift 2
        else
          image="local:"; shift
        fi ;;
      --no-pull)
        pull=false; shift ;;
      --ui-dist)
        [ $# -ge 2 ] || die "--ui-dist needs a directory"
        ui_dist="$2"; shift 2 ;;
      -h|--help) usage ;;
      *) die "unknown option for up: $1 (see stack.sh --help)" ;;
    esac
  done

  # check everything before touching Docker: a missing bind-mount source would be
  # created as an empty directory, and the UI would come up blank
  if [ -n "$ui_dist" ]; then
    [ -f "$ui_dist/index.html" ] || die "--ui-dist $ui_dist has no index.html; build the UI first (cd ui && pnpm build)"
    E2E_UI_DIST="$(cd "$ui_dist" && pwd)"
    export E2E_UI_DIST
    COMPOSE_FILES+=(-f "$E2E_DIR/compose.mount-ui.yml")
  fi
  case "$image" in
    local:*)
      local tarball="${image#local:}"
      if [ -n "$tarball" ] && [ ! -f "$tarball" ]; then
        die "no such core tarball: $tarball"
      fi
      "$E2E_DIR/scripts/image-from-local.sh" "$tarball" opennms/horizon:e2e-local
      image="opennms/horizon:e2e-local" ;;
    oci:*)
      image="$(load_oci "${image#oci:}")" ;;
    *)
      # Registry image: refresh it, and take the amd64 variant, the only one OpenNMS
      # keeps current (published arm64 images are stale). Docker Desktop runs it
      # under emulation on Apple silicon, which mainly slows startup.
      if [ "$pull" = false ]; then
        docker image inspect "$image" >/dev/null 2>&1 || die "--no-pull: no image $image here"
      elif ! docker pull -q --platform "$E2E_IMAGE_PLATFORM" "$image" >/dev/null; then
        docker image inspect "$image" >/dev/null 2>&1 || die "cannot pull $image"
        echo "stack.sh: could not pull $image; using the copy already here" >&2
      fi ;;
  esac

  export OPENNMS_IMAGE="$image"

  # The database and etc/ (an anonymous volume compose would carry over) belong to the build
  # that created them. Another image, a rebuild under the same tag included, or a container
  # that is stopped or unhealthy, starts afresh: otherwise the installer is skipped and new
  # code runs on old config and schema, or a broken install is kept. A container that is
  # still starting (an earlier `up` was interrupted) is kept: `compose up --wait` waits for it.
  local current state health wanted
  current="$(docker inspect -f '{{.Image}}' "$PROJECT-horizon-1" 2>/dev/null || true)"
  state="$(docker inspect -f '{{.State.Status}}' "$PROJECT-horizon-1" 2>/dev/null || true)"
  health="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{end}}' "$PROJECT-horizon-1" 2>/dev/null || true)"
  wanted="$(docker image inspect -f '{{.Id}}' "$OPENNMS_IMAGE")"
  if [ -n "$current" ] && { [ "$current" != "$wanted" ] || [ "$state" != running ] \
      || { [ "$health" != healthy ] && [ "$health" != starting ]; }; }; then
    if [ "$current" != "$wanted" ]; then
      state="built from another image"
    elif [ "$state" = running ]; then
      state="${health:-no health status}"
    fi
    echo "Replacing the stack ($state) with a fresh database..."
    compose down -v --remove-orphans
  fi

  echo "Starting OpenNMS ($OPENNMS_IMAGE${E2E_UI_DIST:+, UI from $E2E_UI_DIST}); this can take a few minutes..."
  compose up -d --wait --wait-timeout 900
  echo "OpenNMS is up: http://localhost:$E2E_OPENNMS_PORT/opennms/ (admin/admin)"
}

[ $# -ge 1 ] || usage 1
cmd="$1"; shift
# `pnpm stack:up -- --local` passes the -- through
[ "${1:-}" != "--" ] || shift
case "$cmd" in
  up) up "$@" ;;
  down) compose down -v --remove-orphans ;;
  status) compose ps ;;
  logs) compose logs horizon "$@" ;;
  -h|--help|help) usage ;;
  *) die "unknown command: $cmd (see stack.sh --help)" ;;
esac
