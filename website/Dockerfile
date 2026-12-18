# syntax=docker/dockerfile:1
# Build: static Astro site. Runtime: unprivileged nginx serving files only (no Node at runtime).
#
# Base images are pinned by digest (tag kept for readability) so a rebuild of the same commit gives the same image.
# mirror.gcr.io serves the Docker Hub images under the same digests (Docker Hub answers 429 to shared runners);
# MIRROR= (empty) pulls from Docker Hub instead.
ARG MIRROR=mirror.gcr.io/
FROM ${MIRROR}library/node:22-alpine@sha256:83d923b3c7447fd998cbada9d918d67f64efc7375a104f4ce681f0e8cd496400 AS build
WORKDIR /app
ENV ASTRO_TELEMETRY_DISABLED=1
COPY package.json package-lock.json ./
# Optional CA for networks that re-sign TLS (build sandbox only): passed as a BuildKit secret, never stored in a layer.
# Without --secret id=extra_ca,... the file is absent and npm uses the public CAs only.
RUN --mount=type=secret,id=extra_ca,required=false \
    if [ -s /run/secrets/extra_ca ]; then export NODE_EXTRA_CA_CERTS=/run/secrets/extra_ca; fi; \
    npm ci --omit=dev --no-audit --no-fund
COPY . .
RUN npm run build

FROM ${MIRROR}nginxinc/nginx-unprivileged:1.29-alpine@sha256:0c79d56aee561a1d81c63f00eee5fb5fe29279560cdc55e91425133104c7fbe6
COPY deploy/nginx.conf /etc/nginx/nginx.conf
COPY --from=build /app/dist /usr/share/nginx/voltnav
USER 101
EXPOSE 8080
