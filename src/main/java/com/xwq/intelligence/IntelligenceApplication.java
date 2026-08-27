package com.xwq.intelligence;

import io.github.cdimascio.dotenv.Dotenv;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@EnableJpaAuditing
public class IntelligenceApplication {

    public static void main(String[] args) {
        // 启动前加载项目根目录的 .env 到系统属性
        // ignoreIfMissing: 没有 .env 也不报错（生产环境用真实环境变量）
        Dotenv.configure()
            .ignoreIfMissing()
            .systemProperties()
            .load();
        SpringApplication.run(IntelligenceApplication.class, args);
    }

}
