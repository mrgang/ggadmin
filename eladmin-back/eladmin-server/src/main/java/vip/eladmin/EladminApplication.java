/*
 *  Copyright 2019-2025 Zheng Jie
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package vip.eladmin;

import io.swagger.annotations.Api;
import lombok.extern.slf4j.Slf4j;
import vip.eladmin.common.annotation.rest.AnonymousGetMapping;
import vip.eladmin.common.utils.SpringBeanHolder;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.ApplicationPidFileWriter;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.bind.annotation.RestController;

/**
 * 开启审计功能 -> @EnableJpaAuditing
 *
 * @author Zheng Jie
 * @date 2018/11/15 9:20:19
 */
@Slf4j
@RestController
@Api(hidden = true)
@SpringBootApplication
@EnableTransactionManagement
@EnableJpaAuditing(auditorAwareRef = "auditorAware")
public class EladminApplication {

    public static void main(String[] args) {
        requireActiveProfile(args);
        SpringApplication springApplication = new SpringApplication(EladminApplication.class);
        // 监控应用的PID，启动时可指定PID路径：--spring.pid.file=/home/eladmin/app.pid
        // 或者在 application.yml 添加文件路径，方便 kill，kill `cat /home/eladmin/app.pid`
        springApplication.addListeners(new ApplicationPidFileWriter());
        ConfigurableApplicationContext context = springApplication.run(args);
        String port = context.getEnvironment().getProperty("server.port");
        log.info("---------------------------------------------");
        log.info("Local: http://localhost:{}", port);
        log.info("Swagger: http://localhost:{}/doc.html", port);
        log.info("---------------------------------------------");
    }

    /** 启动前强制校验环境：禁止在未指定 spring.profiles.active 时以空配置启动。 */
    private static void requireActiveProfile(String[] args) {
        String active = System.getenv("SPRING_PROFILES_ACTIVE");
        if (isBlank(active)) {
            active = System.getProperty("spring.profiles.active");
        }
        if (isBlank(active) && args != null) {
            String prefix = "--spring.profiles.active=";
            for (String arg : args) {
                if (arg != null && arg.startsWith(prefix)) {
                    active = arg.substring(prefix.length());
                    break;
                }
            }
        }
        if (isBlank(active)) {
            throw new IllegalStateException("必须通过 SPRING_PROFILES_ACTIVE 指定 spring.profiles.active");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    @Bean
    public SpringBeanHolder springContextHolder() {
        return new SpringBeanHolder();
    }

    /**
     * 访问首页提示
     *
     * @return /
     */
    @AnonymousGetMapping("/")
    public String index() {
        return "Backend service started successfully";
    }
}
