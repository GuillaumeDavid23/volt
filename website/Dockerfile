# syntax=docker/dockerfile:1
# Build: static Astro site. Runtime: unprivileged nginx serving files only (no Node at runtime).
ARG MIRROR=mirror.gcr.io/
FROM ${MIRROR}library/node:22-alpine AS build
WORKDIR /app
ENV ASTRO_TELEMETRY_DISABLED=1
COPY package.json package-lock.json ./
RUN npm ci --omit=dev --no-audit --no-fund
COPY . .
RUN npm run build

FROM ${MIRROR}nginxinc/nginx-unprivileged:1.29-alpine
COPY deploy/nginx.conf /etc/nginx/nginx.conf
COPY --from=build /app/dist /usr/share/nginx/html
USER 101
EXPOSE 8080
