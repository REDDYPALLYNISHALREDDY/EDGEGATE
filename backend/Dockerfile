FROM eclipse-temurin:21-jre-noble
ENV DEBIAN_FRONTEND=noninteractive \
    PLAYWRIGHT_BROWSERS_PATH=/ms-playwright \
    LOCALELENS_ARTIFACTS_DIR=/data/artifacts \
    LANG=C.UTF-8 \
    LC_ALL=C.UTF-8

RUN apt-get update \
 && apt-get install -y --no-install-recommends \
      curl \
      unzip \
      libatomic1 \
      fontconfig \
      fonts-noto-core \
      fonts-noto-ui-core \
 && fc-cache -fv \
 && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY app.jar /app/app.jar

RUN mkdir -p /ms-playwright /data/artifacts /tmp/pw \
 && unzip -q /app/app.jar "BOOT-INF/lib/*" -d /tmp/pw \
 && java -cp "/tmp/pw/BOOT-INF/lib/*" com.microsoft.playwright.CLI install --with-deps chromium \
 && rm -rf /tmp/pw /var/lib/apt/lists/*

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]