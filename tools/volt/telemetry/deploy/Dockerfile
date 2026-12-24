# Build context: tools/volt/telemetry (see compose.yaml). Standard library only: no pip install, no third-party code.
FROM mirror.gcr.io/library/python:3.12-alpine
RUN apk add --no-cache tzdata && adduser -D -H -u 10002 telemetry && mkdir -p /data && chown telemetry /data
WORKDIR /app
COPY store.py erasures.py corpus.py energy_corpus.py analysis.py report.py server.py manage.py health.py crash_report.py tombstone.py event_schema.json openapi.json consent_levels.json ./
COPY dashboard ./dashboard
USER telemetry
ENV PYTHONUNBUFFERED=1 TZ=Europe/Paris DB_PATH=/data/telemetry.db PORT=8090 LISTEN_HOST=127.0.0.1
HEALTHCHECK --interval=60s --timeout=5s CMD wget -q -O- http://127.0.0.1:${PORT}/healthz || exit 1
CMD ["python3", "server.py"]
