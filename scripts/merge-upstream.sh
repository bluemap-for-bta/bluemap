#!/usr/bin/env bash
# BlueMap for BTA: starts merging an upstream BlueMap release into the fork's `bta` branch.
# Usage (fork root, clean `bta` checkout):  scripts/merge-upstream.sh v5.32
# Does the mechanical part only, then stops before committing. The rest: docs/updating-from-upstream.md
set -euo pipefail

tag="${1:?usage: scripts/merge-upstream.sh <upstream tag, e.g. v5.32>}"
[ -z "$(git status --porcelain --ignore-submodules=none)" ] || { echo "working tree not clean"; exit 1; }

git fetch --no-recurse-submodules upstream "refs/tags/$tag:refs/tags/$tag"
base="$(git describe --tags --abbrev=0 --match 'v[0-9]*' HEAD)"
echo "Merging $tag into $(git rev-parse --abbrev-ref HEAD) (last upstream release merged: $base)"

# no-renames: the fork deleted many files, and rename detection pairs upstream's new files with unrelated fork files
log="$(git rev-parse --git-dir)/merge-upstream.log"
git merge --no-commit --no-ff -X no-renames "$tag" > "$log" 2>&1 || true
echo "(git's merge output: $log)"

# Files the fork removed stay removed, also when upstream changed them ...
git status --porcelain | awk '$1 == "DU" { print substr($0, 4) }' | while IFS= read -r path; do
	git rm -q -- "$path"; echo "kept removed:  $path"
done
# ... or added new files in a folder the fork removed (e.g. another platform, Anvil chunk versions).
git diff --cached --name-only --diff-filter=A HEAD | while IFS= read -r path; do
	if ! git cat-file -e "HEAD:$(dirname "$path")" 2>/dev/null; then
		git rm -q -f -- "$path"; echo "dropped new:   $path"
	fi
done

echo
echo "== Upstream's new files (check each belongs in the fork):"
git diff --cached --name-only --diff-filter=A HEAD | sed 's/^/  /'
echo "== Dependency changes (anything needing Java 21+ must stay on the old version):"
git diff --cached HEAD -- gradle/libs.versions.toml | grep '^[-+][^-+]' | sed 's/^/  /' || true
upstreamApi="$(git rev-parse "$tag:api")"
echo "== API submodule: upstream uses BlueMapAPI $upstreamApi; merge it into bluemap-api's bta branch, then point api/ at the result"
echo "== Still conflicted (resolve by hand):"
git diff --name-only --diff-filter=U | sed 's/^/  /'
