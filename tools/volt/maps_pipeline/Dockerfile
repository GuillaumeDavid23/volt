# VoltNav map production image. Build from the repository root:
#   docker build -f tools/volt/maps_pipeline/Dockerfile -t voltmaps:<commit> .
# Only the generator tools are compiled (no Qt GUI, no app). Context filter: Dockerfile.dockerignore.

# BASE can point to a mirror (e.g. mirror.gcr.io/library/ubuntu:24.04) when Docker Hub rate-limits.
ARG BASE=ubuntu:24.04
FROM ${BASE} AS build
ARG DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
      build-essential cmake ninja-build git python3 zlib1g-dev libgl-dev qt6-base-dev ca-certificates \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /src
# The chain's own scripts are copied in the final stage, so editing them doesn't recompile.
COPY --exclude=tools/volt/maps_pipeline --exclude=tools/python . /src
RUN cmake --preset release -B /build -DSKIP_QT_GUI=ON -DBUILD_TESTING=OFF -DBUILD_DEV_SANDBOX=OFF \
    && cmake --build /build --target generator_tool mwm_diff_tool world_roads_builder_tool \
         volt_routing_bench volt_search_bench \
    && mkdir -p /opt/osmctools \
    && cc -O2 -o /opt/osmctools/osmconvert tools/osmctools/osmconvert.c -lz \
    && cc -O2 -o /opt/osmctools/osmfilter tools/osmctools/osmfilter.c \
    && cc -O2 -o /opt/osmctools/osmupdate tools/osmctools/osmupdate.c

FROM ${BASE}
ARG DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
      python3 python3-venv time curl rsync openssh-client openssl util-linux ca-certificates libqt6core6t64 libqt6network6 zlib1g \
      osmium-tool xz-utils \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /build/generator_tool /build/mwm_diff_tool /build/world_roads_builder_tool \
     /build/volt_routing_bench /build/volt_search_bench /opt/voltmaps/bin/
COPY --from=build /opt/osmctools /opt/osmctools
COPY --from=build /src/data /opt/omim/data
COPY tools/python /opt/omim/tools/python
# maps_generator's Python dependencies (filelock, requests, blake3 for countries.txt), pinned by its requirements.
# Behind a TLS-intercepting proxy: docker build --secret id=extra_ca,src=<ca-bundle.pem> ...
RUN --mount=type=secret,id=extra_ca,required=false \
    if [ -f /run/secrets/extra_ca ]; then export PIP_CERT=/run/secrets/extra_ca; fi \
    && python3 -m venv /opt/venv \
    && /opt/venv/bin/pip install --no-cache-dir -r /opt/omim/tools/python/maps_generator/requirements.txt \
    && /opt/venv/bin/pip install --no-cache-dir osmium==4.0.2
ENV PATH=/opt/venv/bin:$PATH
COPY tools/volt/maps_pipeline /opt/voltmaps/pipeline
COPY tools/volt/maps_pipeline/vps/voltmaps_vps.py /usr/local/bin/voltmaps-vps
# Unprivileged user; the work dir is a volume.
RUN useradd -r -u 990 -m voltmaps && mkdir -p /work && chown voltmaps /work /opt/omim/tools/python/maps_generator/var/etc
USER voltmaps
ENV VOLTMAPS_CONFIG=/work/voltmaps.json PYTHONDONTWRITEBYTECODE=1
ENTRYPOINT ["python3", "/opt/voltmaps/pipeline/voltmaps.py"]
CMD ["status"]
