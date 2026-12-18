FROM ghcr.io/navikt/sif-baseimages/java-chainguard-25:2026.12.17.1429Z

LABEL org.opencontainers.image.source=https://github.com/navikt/pleiepenger-barn-uttak

WORKDIR /app
COPY server/target/app.jar ./
