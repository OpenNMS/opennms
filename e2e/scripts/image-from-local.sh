#!/usr/bin/env bash
# Build a Horizon container image from an existing local build, without another Maven build.
#
# A local build bakes its own install path (OPENNMS_HOME) into scripts and config files, while
# the image expects /opt/opennms. This script unpacks the core tarball, rewrites that path,
# and builds the image with opennms-container/core/Dockerfile as-is.
#
# usage: image-from-local.sh [core-tarball] [image-tag]
#   core-tarball  default: newest opennms-full-assembly/target/*-core.tar.gz
#   image-tag     default: opennms/horizon:e2e-local
#
# Stages about 1 GB in a new directory under $E2E_WORK_DIR (default $TMPDIR or /tmp) and removes it.
#
# Uses the tarball, not target/opennms-*: the installer has already configured that directory.
set -euo pipefail

REPO="$(cd "$(dirname "$0")/../.." && pwd)"
# shellcheck disable=SC2012 # newest by mtime; Maven artifact names are plain
SRC="${1:-$(ls -t "$REPO"/opennms-full-assembly/target/*-core.tar.gz 2>/dev/null | head -1 || true)}"
TAG="${2:-opennms/horizon:e2e-local}"
NEW_HOME="/opt/opennms"

if [ -z "$SRC" ] || [ ! -f "$SRC" ]; then
  echo "No core tarball found${SRC:+ at $SRC}." >&2
  echo "Build and assemble OpenNMS first (opennms-full-assembly/target/*-core.tar.gz), or pass the tarball path." >&2
  exit 1
fi

# the staged tree is over 1 GB: never leave it behind
WORK="$(mktemp -d "${E2E_WORK_DIR:-${TMPDIR:-/tmp}}/opennms-e2e-image.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT
CTX="$WORK/ctx"
ROOT="$CTX/tarball-root"
mkdir -p "$ROOT"

t0=$(date +%s)
echo "### unpacking $SRC"
tar -x -z -C "$ROOT" -f "$SRC"
cp -R "$REPO/opennms-container/core/Dockerfile" "$REPO/opennms-container/core/container-fs" "$CTX/"
t1=$(date +%s)

OLD_HOME="$(sed -n 's/^OPENNMS_HOME="\(.*\)"$/\1/p' "$ROOT/bin/opennms" | head -1)"
if [ -z "$OLD_HOME" ]; then
  echo "Cannot read OPENNMS_HOME from bin/opennms in $SRC." >&2
  exit 1
fi
echo "### install path in this build: $OLD_HOME"

if [ "$OLD_HOME" != "$NEW_HOME" ]; then
  # text files: rewrite the path in place (perl, so it works with both BSD and GNU tools)
  # shellcheck disable=SC2016 # $ENV{...} is expanded by perl, not the shell
  grep -rlIF -- "$OLD_HOME" "$ROOT" | tr '\n' '\0' | OLD="$OLD_HOME" NEW="$NEW_HOME" \
    xargs -0 perl -pi -e 's/\Q$ENV{OLD}\E/$ENV{NEW}/g' || true

  # precompiled Jasper reports hold the path in binary form; OpenNMS recompiles a report
  # from its (rewritten) .jrxml when the .jasper file is missing
  find "$ROOT/etc/report-templates" -name '*.jasper' -delete

  # text entries inside jars, e.g. lib/opennms_install.jar!installer.properties
  python3 -I - "$ROOT" "$OLD_HOME" "$NEW_HOME" <<'PY'
import os, shutil, sys, zipfile
root, old, new = sys.argv[1], sys.argv[2].encode(), sys.argv[3].encode()
for d, _, files in os.walk(root):
    for f in files:
        if not f.endswith(('.jar', '.war', '.kar', '.zip')):
            continue
        path = os.path.join(d, f)
        with zipfile.ZipFile(path) as src:
            if not any(old in src.read(i) for i in src.infolist()):
                continue
            tmp = path + '.tmp'
            with zipfile.ZipFile(tmp, 'w') as dst:
                for info in src.infolist():
                    data = src.read(info)
                    if old in data:
                        data = data.replace(old, new)
                        print(f"  patched {os.path.relpath(path, root)}!{info.filename}")
                    dst.writestr(info, data)
        shutil.move(tmp, path)
PY

  remaining="$( (grep -rlF -- "$OLD_HOME" "$ROOT" || true) | wc -l | tr -d ' ')"
  echo "### files still containing the old path: $remaining"
  if [ "$remaining" != "0" ]; then
    grep -rlF -- "$OLD_HOME" "$ROOT" | sed "s#^$ROOT/#  #" >&2
    echo "The install path is still baked into the files above; the image would not work." >&2
    exit 1
  fi
fi
t2=$(date +%s)

echo "### docker build -> $TAG"
docker build -q -t "$TAG" "$CTX"
t3=$(date +%s)

echo "### built $TAG in $((t3 - t0))s (unpack $((t1 - t0))s, rewrite $((t2 - t1))s, docker build $((t3 - t2))s)"
