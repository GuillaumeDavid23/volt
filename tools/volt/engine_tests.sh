#!/usr/bin/env bash
# Builds and runs C++ unit tests of the engine on Linux, the same way in the CI and on a PC.
#   engine_tests.sh [suite ...]      no suite: every suite of `modules.py ci`
#   BUILD=build-xxx chooses the folder, JOBS=2 limits the memory used. The results are in $BUILD/junit.xml.
#   Drawing tests that need a GPU, whole maps or the network are left out (NOT_IN_CI in modules.py).
set -euo pipefail
cd "$(dirname "$0")/../.."
BUILD="${BUILD:-build/engine-tests}"
if [ $# -eq 0 ]; then
  read -ra suites <<< "$(python3 tools/volt/modules.py ci | sed -n 's/^cpp=//p')"
  set -- "${suites[@]}"
fi

if command -v ccache > /dev/null; then
  export CMAKE_C_COMPILER_LAUNCHER=ccache CMAKE_CXX_COMPILER_LAUNCHER=ccache
fi
# Outside the CI, sources are joined 8 by 8 and not 50 by 50: a changed file compiles in 11 s instead of 53.
cmake --preset debug -B "$BUILD" -DSKIP_QT_GUI=ON -DCMAKE_UNITY_BUILD_BATCH_SIZE="$([ -n "${CI:-}" ] && echo 50 || echo 8)" \
  -DOMIM_TESTS_IN_PARTS="map_tests;generator_tests" -DCMAKE_CXX_FLAGS=-g1 -DCMAKE_C_FLAGS=-g1

# A suite whose library is not built without the desktop app (qt_tests) has no target here.
known=$(ninja -C "$BUILD" -t targets all | sed -n 's/^\([a-z0-9_]*_tests\): .*/\1/p')
targets=()
for s in "$@"; do
  if grep -qx "$s" <<< "$known"; then targets+=("$s"); else echo "No target $s in this configuration"; fi
done
[ ${#targets[@]} -gt 0 ] || { echo "None of these suites can be built: $*"; exit 1; }

cmake --build "$BUILD" ${JOBS:+-j "$JOBS"} --target "${targets[@]}"
pattern="^($(IFS='|'; echo "${targets[*]}"))(_part[012])?\$"
ctest --test-dir "$BUILD" --output-on-failure --output-junit junit.xml --no-tests=error -j "$(nproc)" -L omim-test -R "$pattern"
