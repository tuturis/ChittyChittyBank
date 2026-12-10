FROM mcr.microsoft.com/devcontainers/base:bookworm@sha256:06701e75787b0b948709e803f95b42cabf37607b1c308c57471d6f0252149d87

ENV JAVA_HOME=/opt/liberica-jdk8
ENV PATH="${JAVA_HOME}/bin:${PATH}"

RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      ca-certificates curl fonts-dejavu-core git jq libasound2 libgl1 libgtk2.0-0 \
      libgtk-3-0 libxtst6 libxxf86vm1 unzip xauth xvfb \
    && rm -rf /var/lib/apt/lists/*

# The Full JDK includes the JavaFX 8 classes and Linux desktop libraries.
RUN curl --fail --location --retry 3 --output /tmp/jdk.tar.gz \
      'https://github.com/bell-sw/Liberica/releases/download/8u514%2B5/bellsoft-jdk8u514%2B5-linux-amd64-full.tar.gz' \
    && echo '400accdc5742287938e60e8a4d1454a71dd24892e0e20a38f582fe65b4ad934a  /tmp/jdk.tar.gz' | sha256sum --check \
    && mkdir -p "${JAVA_HOME}" \
    && tar -xzf /tmp/jdk.tar.gz --strip-components=1 -C "${JAVA_HOME}" \
    && rm /tmp/jdk.tar.gz \
    && javac -version \
    && test -r "${JAVA_HOME}/jre/lib/ext/jfxrt.jar"
