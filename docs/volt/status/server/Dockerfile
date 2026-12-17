# Build context: docs/volt/status (see compose.yaml), so status.py is shared with the repository tooling.
FROM python:3.12-alpine
RUN apk add --no-cache tzdata && adduser -D -H -u 10001 dash && mkdir -p /data && chown dash /data
WORKDIR /app
COPY status.py dashboard.html server/server.py ./
USER dash
ENV PYTHONUNBUFFERED=1 TZ=Europe/Paris
HEALTHCHECK --interval=60s --timeout=5s CMD wget -q -O- http://127.0.0.1:${PORT:-8080}/healthz || exit 1
CMD ["python3", "server.py"]
