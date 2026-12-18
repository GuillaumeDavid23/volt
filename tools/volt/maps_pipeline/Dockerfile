# VoltNav map production image. Build from the repository root:
#   docker build -f tools/volt/maps_pipeline/Dockerfile -t voltmaps:<commit> .
# Only the generator tools are compiled (no Qt GUI, no app).

FROM ubuntu:24.04 AS build
ARG DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
      build-essential clang cmake ninja-build git python3 zlib1g-dev libgl-dev \
      qt6-base-dev qt6-svg-dev libxrandr-dev libxinerama-dev libxcursor-dev libxi-dev libxkbcommon-dev \
      ca-certificates \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /src
COPY . /src
RUN cmake --preset debug -B /build -DCMAKE_BUILD_TYPE=Release -DSKIP_QT_GUI=ON -DBUILD_TESTING=OFF \
    && cmake --build /build --target generator_tool mwm_diff_tool world_roads_builder_tool \
         volt_routing_bench volt_search_bench \
    && mkdir -p /opt/osmctools \
    && cc -O2 -o /opt/osmctools/osmconvert tools/osmctools/osmconvert.c -lz \
    && cc -O2 -o /opt/osmctools/osmfilter tools/osmctools/osmfilter.c \
    && cc -O2 -o /opt/osmctools/osmupdate tools/osmctools/osmupdate.c

FROM ubuntu:24.04
ARG DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
      python3 time curl rsync openssh-client util-linux ca-certificates libqt6core6t64 zlib1g \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /build/generator_tool /build/mwm_diff_tool /build/world_roads_builder_tool \
     /build/volt_routing_bench /build/volt_search_bench /opt/voltmaps/bin/
COPY --from=build /opt/osmctools /opt/osmctools
COPY --from=build /src/data /opt/omim/data
COPY --from=build /src/tools/python /opt/omim/tools/python
COPY --from=build /src/tools/volt/maps_pipeline /opt/voltmaps/pipeline
# Unprivileged user; the work dir is a volume.
RUN useradd -r -u 990 -m voltmaps && mkdir -p /work && chown voltmaps /work /opt/omim/tools/python/maps_generator/var/etc
USER voltmaps
ENV VOLTMAPS_CONFIG=/work/voltmaps.json PYTHONDONTWRITEBYTECODE=1
ENTRYPOINT ["python3", "/opt/voltmaps/pipeline/voltmaps.py"]
CMD ["status"]
