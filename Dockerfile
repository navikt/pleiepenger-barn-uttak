FROM ghcr.io/navikt/sif-baseimages/java-chainguard-25:2026.12.28.0714Z

LABEL org.opencontainers.image.source=https://github.com/navikt/pleiepenger-barn-uttak

WORKDIR /app
COPY server/target/app.jar ./
