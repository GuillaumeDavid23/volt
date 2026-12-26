#!/usr/bin/env bash
# Builds the code of the national generation of 26/12 on top of the 6.1 candidate.
# Usage: apply.sh <repo checkout>   (fetches origin, creates local branch maps-261227-generation)
# Result: tree 084e44faed50048d882906966326dfed1acbbe0b, the tree checked in the cloud (afe87d2aa).
set -euo pipefail
repo=${1:?repo}
here=$(cd "$(dirname "$0")" && pwd)
cd "$repo"
git fetch -q origin ebbb1a229 a40016032 2>/dev/null || git fetch -q origin claude/voltnav-61-candidate claude/project-thread-ewlifn
git switch -q -c maps-261227-generation ebbb1a229
git am -q --committer-date-is-author-date "$here"/0*.patch
git checkout a40016032 -- tools/volt/maps_pipeline tools/python/maps_generator/generator/env.py \
  generator/world_roads_builder/world_roads_builder.cpp \
  generator/world_roads_builder/world_roads_builder_tool/world_roads_builder_tool.cpp
git commit -q -s -m "[tools] Map pipeline of claude/project-thread-ewlifn a40016032 for the national generation"
tree=$(git rev-parse HEAD^{tree})
test "$tree" = 084e44faed50048d882906966326dfed1acbbe0b || { echo "tree $tree differs from the checked one" >&2; exit 1; }
echo "OK maps-261227-generation $(git rev-parse HEAD) tree $tree"
