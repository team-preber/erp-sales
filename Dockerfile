# 백엔드 서비스 공통 Dockerfile
# Jenkins가 ./gradlew clean build로 만든 실행 jar를 받아 이미지로 만듦

# 1단계: 실행 jar를 Spring Boot 레이어별 디렉터리로 풀기
FROM eclipse-temurin:25-jre-noble AS extract
WORKDIR /workspace
COPY build/libs/*.jar ./
RUN set -eu; \
    JAR="$(ls *.jar | grep -v -- '-plain.jar$')"; \
    java -Djarmode=tools -jar "$JAR" extract --layers --launcher --destination extracted; \
    mkdir -p extracted/dependencies extracted/spring-boot-loader \
             extracted/snapshot-dependencies extracted/application

# 2단계: 실행 이미지
FROM eclipse-temurin:25-jre-noble
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app

# 자주 안 바뀌는 것부터 복사해서, 코드만 바뀐 배포에서는 마지막 레이어만 새로 만들고 올린다
COPY --from=extract /workspace/extracted/dependencies/ ./
COPY --from=extract /workspace/extracted/spring-boot-loader/ ./
COPY --from=extract /workspace/extracted/snapshot-dependencies/ ./
COPY --from=extract /workspace/extracted/application/ ./

USER app
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
