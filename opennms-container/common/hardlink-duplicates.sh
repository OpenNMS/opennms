#!/usr/bin/env bash
#
# Licensed to The OpenNMS Group, Inc (TOG) under one or more
# contributor license agreements.  See the LICENSE.md file
# distributed with this work for additional information
# regarding copyright ownership.
#
# TOG licenses this file to You under the GNU Affero General
# Public License Version 3 (the "License") or (at your option)
# any later version.  You may not use this file except in
# compliance with the License.  You may obtain a copy of the
# License at:
#
#      https://www.gnu.org/licenses/agpl-3.0.txt
#
# Unless required by applicable law or agreed to in writing,
# software distributed under the License is distributed on an
# "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
# either express or implied.  See the License for the specific
# language governing permissions and limitations under the
# License.
#

##
# Hardlink identical archives in an unpacked OpenNMS assembly, e.g. the copies
# of the same jar in lib/ and system/ (Horizon) or repositories/ and system/
# (Minion).
#
#   hardlink-duplicates.sh <directory>
#
# Only *.jar, *.kar and *.war are linked, and only when content, mode and
# owner are identical, so no path changes its permissions or ownership.
#
# etc/, data/ and deploy/ are never linked. They hold user-editable files and
# are declared as VOLUMEs; Docker keeps hardlinks when it populates a volume
# from the image, so an in-place edit of one linked file would silently change
# the others too. The script fails if any file there ends up hardlinked.
#
# Run it after the last step that changes these files (chmod, chown, ...):
# such a change copies each path up separately and breaks the links.
##

set -o errexit -o nounset -o pipefail

DIR="${1:?directory}"
cd "${DIR}"

# Paths are processed line by line below.
# -print -quit instead of "| grep -q": under pipefail, find can be killed by
# SIGPIPE once grep exits, which would make the check pass when it should fail.
if [[ -n "$(find . \( -name $'*\n*' -o -name '*\\*' \) -print -quit)" ]]; then
  echo "hardlink-duplicates: file names with newlines or backslashes are not supported" >&2
  exit 1
fi

WORK="$(mktemp -d)"
trap 'rm -rf "${WORK}"' EXIT

# Three line-aligned lists (xargs without -P keeps the input order).
find . \( -path ./etc -o -path ./data -o -path ./deploy \) -prune -o \
  -type f -size +0 \( -name '*.jar' -o -name '*.kar' -o -name '*.war' \) -print0 \
  | sort -z > "${WORK}/paths0"
xargs -0 -r sha256sum < "${WORK}/paths0" | cut -c1-64 > "${WORK}/hash"
xargs -0 -r stat -c '%a:%u:%g' < "${WORK}/paths0" > "${WORK}/meta"
tr '\0' '\n' < "${WORK}/paths0" > "${WORK}/paths"

# "<hash>:<mode>:<uid>:<gid> <path>", grouped by key; the first path of each
# group is kept and the others are linked to it.
paste -d' ' "${WORK}/hash" "${WORK}/meta" "${WORK}/paths" \
  | awk '{ k = $1 ":" $2; print k, substr($0, length($1) + length($2) + 3) }' \
  | sort -k1,1 -k2 > "${WORK}/keyed"

linked=0
prev_key=""; canon=""
while read -r key path; do
  if [[ "${key}" == "${prev_key}" ]]; then
    ln -f "${canon}" "${path}"
    linked=$((linked + 1))
  else
    prev_key="${key}"; canon="${path}"
  fi
done < "${WORK}/keyed"

volumes=()
for d in etc data deploy; do [[ -d "${d}" ]] && volumes+=("./${d}"); done
bad=""
if [[ ${#volumes[@]} -gt 0 ]]; then
  bad="$(find "${volumes[@]}" -type f -links +1 -print -quit)"
fi
if [[ -n "${bad}" ]]; then
  echo "hardlink-duplicates: hardlinked file in a volume directory: ${bad}" >&2
  exit 1
fi

echo "hardlink-duplicates: hardlinked ${linked} duplicate files"
