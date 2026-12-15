FROM python:3.11-slim as builder
WORKDIR /app
COPY requirements.txt .
RUN pip wheel --no-cache-dir --no-deps --wheel-dir /app/wheels -r requirements.txt

FROM python:3.11-slim
WORKDIR /app
COPY --from=builder /app/wheels /wheels
RUN pip install --no-cache /wheels/*

COPY ./app /app/app
# Run as an unprivileged user (numeric uid so Kubernetes runAsNonRoot can verify it).
# The app only reads /app and listens on 8000; gunicorn's worker heartbeat files go to /tmp.
RUN groupadd --system --gid 10001 app \
 && useradd --system --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin app
USER 10001:10001
# gunicorn (22+) opens a control socket under $HOME by default. Nothing uses
# it, and on a read-only root filesystem it logs an error at every start. Set
# through the environment so it also applies when a deployment overrides CMD.
ENV GUNICORN_CMD_ARGS="--no-control-socket"
# /health runs SELECT 1, so this also fails when the database is unreachable.
HEALTHCHECK --interval=30s --timeout=5s --start-period=15s --retries=3 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=4).status == 200 else 1)"
# Production WSGI/ASGI server
CMD ["gunicorn", "app.main:app", "--workers", "4", "--worker-class", "uvicorn.workers.UvicornWorker", "--bind", "0.0.0.0:8000"]
