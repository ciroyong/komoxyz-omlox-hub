# syntax=docker/dockerfile:1.7
# ============================================================================
# omlox Hub —— 通用 Java 服务镜像
#
# 构建参数：
#   SERVICE      要构建的 Maven 模块名（komoxyz-gateway / komoxyz-entity / ...）
#   BASE_IMAGE   运行阶段基础镜像，统一 eclipse-temurin:21-jre-alpine-3.23
#
# 构建上下文必须是 Maven 仓库根（多模块，komoxyz-common 要一起参与构建）
#   docker build -f Dockerfile --build-arg SERVICE=komoxyz-entity -t komoxyz-entity .
# ============================================================================

ARG BASE_IMAGE=eclipse-temurin:21-jre-alpine-3.23

# ---------------------------------------------------------------------------
# 阶段 1：编译
# 用 jdk + maven 镜像，仅构建期存在，不进最终镜像
# ---------------------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-21-alpine AS build

ARG SERVICE
WORKDIR /build

# 依赖走 BuildKit 缓存挂载，镜像层里不留 ~/.m2
COPY . .
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -Dmaven.test.skip=true -pl "${SERVICE}" -am package

# ---------------------------------------------------------------------------
# 阶段 2：解层（Spring Boot 分层，让依赖层可被多服务复用）
# ---------------------------------------------------------------------------
FROM ${BASE_IMAGE} AS extract

ARG SERVICE
WORKDIR /extract
COPY --from=build /build/${SERVICE}/target/*.jar app.jar

# Spring Boot 3.3+ 用 tools；3.2.x 请改成 layertools，否则这一步会失败
RUN java -Djarmode=tools -jar app.jar extract --layers --destination extracted

# ---------------------------------------------------------------------------
# 阶段 3：运行
# ---------------------------------------------------------------------------
FROM ${BASE_IMAGE}

ARG SERVICE
LABEL org.opencontainers.image.title="${SERVICE}" \
      org.opencontainers.image.base.name="eclipse-temurin:21-jre-alpine-3.23"

ENV TZ=Asia/Shanghai \
    APP_HOME=/app \
    LANG=C.UTF-8

# tzdata 必须显式安装：Alpine 基础镜像不带时区数据库，
# 缺了它 ZoneId.systemDefault() 会退化成 UTC，日志时间戳与业务时间整体偏移。
# 非 root 运行：避免容器逃逸影响面，也让 OOM 时的 heap dump 有明确归属。
RUN apk add --no-cache tzdata \
 && addgroup -S -g 10001 app \
 && adduser  -S -u 10001 -G app app \
 && mkdir -p /app /tmp/logs \
 && chown -R app:app /app /tmp/logs

WORKDIR /app

# 分层复制：依赖层几乎不变，改代码时只有 application/ 层失效
COPY --from=extract --chown=app:app /extract/extracted/dependencies/          ./
COPY --from=extract --chown=app:app /extract/extracted/spring-boot-loader/    ./
COPY --from=extract --chown=app:app /extract/extracted/snapshot-dependencies/ ./
COPY --from=extract --chown=app:app /extract/extracted/application/           ./

USER app
EXPOSE 8080

# 不写 -Xmx：容器内存上限由 compose/K8s 给定，MaxRAMPercentage 让它自适应。
# 显式写 -Xmx 会在调小容器内存后变成 OOMKilled 的头号原因。
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/tmp -Duser.timezone=Asia/Shanghai -Dfile.encoding=UTF-8"

# 必须是 exec 形式转交 PID 1，否则 SIGTERM 打在 sh 上，JVM 收不到，
# Spring 的优雅停机（server.shutdown=graceful）永远不会触发，连接被硬切。
#
# 必须用 `-jar app.jar`，不能用 `java <class> org.springframework.boot.loader.launch.JarLauncher`：
# Boot 3.3 的 `-Djarmode=tools ... extract --layers` 把 loader 与业务类都封在 application/app.jar 里
# （spring-boot-loader/ 层是空的），根目录只剩 app.jar + lib/，class 形式的 loader 不在 classpath 上，
# 表现为启动即 ClassNotFoundException: org.springframework.boot.loader.launch.JarLauncher。
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
