# 后端 Dockerfile - 多阶段构建
# Stage 1: 用 Maven 构建
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app

# 先复制 pom，单独下依赖（利用 Docker 缓存，源码没变时这一层不会重跑）
COPY pom.xml .
RUN mvn -B -ntp -DskipTests dependency:go-offline

# 再复制源码并打包
COPY src ./src
RUN mvn -B -ntp -DskipTests package && \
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

# 健康检查
HEALTHCHECK --interval=15s --timeout=3s --retries=5 \
    CMD wget -qO- http://localhost:8080/api/auth/me || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
