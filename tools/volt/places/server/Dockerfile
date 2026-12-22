# VoltNav Places API. Build from tools/volt/places: docker build -f server/Dockerfile -t voltnav-places-api .
FROM python:3.12-slim
RUN useradd --system --uid 990 --home /nonexistent voltplaces
WORKDIR /app
COPY voltplaces/ /app/voltplaces/
COPY server/api.py /app/server/api.py
USER voltplaces
ENV VOLT_PLACES_PACKS=/data/packs PORT=8080 PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
EXPOSE 8080
HEALTHCHECK --interval=60s --timeout=5s CMD python3 -c "import urllib.request;urllib.request.urlopen('http://127.0.0.1:8080/v1/health',timeout=4)"
CMD ["python3", "/app/server/api.py"]
