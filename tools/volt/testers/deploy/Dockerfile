# Build context: tools/volt/testers. Standard library only, as the telemetry service.
FROM mirror.gcr.io/library/python:3.12-alpine
RUN apk add --no-cache tzdata && adduser -D -H -u 10003 testers && mkdir -p /data && chown testers /data
WORKDIR /app
COPY codes.py store.py erasures.py server.py insights.py telemetry_link.py manage.py ./
COPY admin ./admin
USER testers
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 TZ=Europe/Paris DB_PATH=/data/testers.db PORT=8091 LISTEN_HOST=127.0.0.1
HEALTHCHECK --interval=60s --timeout=5s CMD wget -q -O- http://127.0.0.1:${PORT}/healthz || exit 1
CMD ["python3", "server.py"]
