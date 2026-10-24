FROM eclipse-temurin:17-jdk AS build
WORKDIR /build
COPY gradlew ./gradlew
COPY gradle/wrapper ./gradle/wrapper
COPY server/build.gradle.kts ./build.gradle.kts
# server/build.gradle.kts plugin versiyonunu root build.gradle.kts'ten alir; burada
# tek basina derlendigi icin versiyon ve repo'lari settings uzerinden vermek gerekiyor.
RUN printf '%s\n' \
    'pluginManagement {' \
    '    repositories { gradlePluginPortal(); mavenCentral() }' \
    '    plugins { id("org.jetbrains.kotlin.jvm") version "1.9.22" }' \
    '}' \
    'dependencyResolutionManagement {' \
    '    repositories { mavenCentral() }' \
    '}' \
    'rootProject.name = "madplus-lobby"' > settings.gradle.kts
COPY server/src ./src
RUN sh gradlew --no-daemon installDist

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/build/install/madplus-lobby/ ./
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70.0"
CMD ["bin/madplus-lobby"]
