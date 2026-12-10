FROM maven:3.9.16-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
COPY .mvn .mvn
COPY mvnw mvnw
RUN chmod +x mvnw && ./mvnw -B -DskipTests dependency:go-offline
COPY src src
RUN ./mvnw -B -DskipTests package

# Training image. Keeps the build output and the resolved dependency classpath so the
# AChE model can be retrained inside Docker on Windows, Linux or macOS alike, which is
# what spec item C1 asks for without introducing a second language.
FROM build AS trainer
WORKDIR /workspace
RUN ./mvnw -B -DskipTests dependency:build-classpath -Dmdep.outputFile=/workspace/classpath.txt
# Kept on one line on purpose: a continued JSON array is easy to break silently.
# "--" becomes $0 for sh -c, so "$@" expands to the CMD arguments below.
ENTRYPOINT ["/bin/sh", "-c", "exec java -cp \"target/classes:$(cat /workspace/classpath.txt)\" kz.iitu.medicineplatform.ml.TrainAcheBaseline \"$@\"", "--"]
CMD ["--data", "data/processed", "--out", "data/processed/ache-baseline-model.json"]

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 --create-home app
COPY --from=build /workspace/target/medicine-platform-0.0.1-SNAPSHOT.jar app.jar
RUN chown app:app /app/app.jar
USER 10001:10001
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
