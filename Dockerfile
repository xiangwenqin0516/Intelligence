# 后端 Dockerfile - 多阶段构建
# Stage 1: 用 Maven 构建
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app

# 先复制 pom，单独下依赖（利用 Docker 缓存，源码没变时这一层不会重跑）
COPY pom.xml .
RUN mvn -B -ntp -DskipTests dependency:go-offline

# 再复制源码并打包
# 用 -Dmaven.test.skip=true（与 deploy-to-nas.ps1 一致）：-DskipTests 只跳过运行、仍会编译测试，
# 测试源里任何一处编译错误都会打断镜像构建
COPY src ./src
RUN mvn -B -ntp -Dmaven.test.skip=true package && \
    cp target/*.jar app.jar

# Stage 2: 用最小 JRE 镜像运行
FROM eclipse-temurin:17-jre-jammy
WORKDIR /app

# 用非 root 用户跑
RUN addgroup -S spring && adduser -S spring -G spring

# 时区 + 健康检查依赖 wget
ENV TZ=Asia/Shanghai
RUN apt-get update && apt-get install -y --no-install-recommends \
        wget \
    && rm -rf /var/lib/apt/lists/*

COPY --from=build /app/app.jar /app/app.jar
RUN chown spring:spring /app/app.jar

USER spring:spring

EXPOSE 8080

# 健康检查：用 TCP 端口探测
# 原来打 /api/auth/me 恒返回 401 → wget 退出码非 0 → 容器永远 unhealthy（与 compose 的 bash TCP 探测一致）
HEALTHCHECK --interval=15s --timeout=3s --retries=5 \
    CMD bash -c '</dev/tcp/127.0.0.1/8080' || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
