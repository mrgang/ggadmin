package vip.eladmin;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.web.server.LocalServerPort;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CI 冒烟测试：用 testcontainers 拉起真实 MySQL（导入 sql/eladmin.sql 种子）与 Redis，
 * 完整启动 Spring Boot 上下文并请求匿名接口，验证运行时装配（open-in-view、
 * Redisson、TokenProvider/RsaProperties 启动校验等）没有回归。
 *
 * 本地运行：mvn -pl eladmin-server -am verify（需 Docker；无 Docker 时自动跳过）。
 *
 * 文件中的 JWT/RSA 常量是仅用于本测试的固定测试值，不用于任何真实环境。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("prod")
@Testcontainers(disabledWithoutDocker = true)
class SmokeBootApplicationTests {

    private static final String TEST_JWT_SECRET =
            "2DzJzFJ2By5q9WXufFyZ+QIbFvRZk8zoXtCbrq3lO8mPdtBpbGGJ01NcrqfEVTn3i2BzbNVssfeKFo37v+Pp6w==";

    private static final String TEST_RSA_PRIVATE_KEY =
            "MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQC91KyWtk/qv4mex+TKqih00hXWcn7RrU45eGiriOCNOByyXZ4qwsm4K+W4M9jJzZmPUwREB6Mn9B8ZtcfrEiTU6pXc44F1+ahg/90jAbk+kmBvbgE6kEaCEP+4Zqsr607Bnaym0G3OIzGSQZDE2faHUzZldTO49TUNIEJ7K1WDW7IgCz9zIJ7njqkP2wfvn9NHx9x+jAdCKdEu8csAhYKPHfvA5KZ925fu+7ljNq+N2B8n5I+yDw3Yt9jSA4kQWSXu7OI/LRHB19hHOM1c/hVmIilee0oDkMmeD8mlaNjLtpW1TdonStliVYdjeZU/CSeMu88WAuYTnqYghKD9mvh9AgMBAAECggEAT9lYq6COZzEgQ1DT9Uez8se39dd9btdWUyhJ5vWRdvWGZKSqdlQvI7AbVetBIknAcSA7aB5KS/EM7/Sd3kxof8MZPKvZ9fUJFZwquaHs+Nv7goOkMq0ja2yZFEjjcXruStT3HcgImDAHlvzLV3JTl8Kx2+V71y4VnarXLBYjRzgdLeI6oGgvmLEgEw4kcQFPs+ER96kduJ0VeJ8T+TT0lRkFZeFqkJPui5TDvcHqUNjgxPfo6GaWILVN0slzJFcSbjgkk994/fQtG7TIUqRZZSY3yhT2FWyDt4eS7CM4uZ4G+nYhaT7KMUiUqWdtAFsJ/NIRMqZjY/p3RQ/KQUUYBQKBgQD35FlL6gGv+1LDbz6dO+bTRynmAiWVJtEzeDP57uCDJB7NAHWKX1YaO+0l0zf+IhhtcHmHCLh+1PHdxXbxbEwO/X8ekcQMU8HHPet3YlDaLvtw4/3u0MqxSk3vHMFXvCMqmh9+ApQ4yK+P0EnjbOes1tQ8ltO+Cgno552UZjMhEwKBgQDECiqm7Ph8vzAa95hmgzGiSBjaIKiNct0WMv1Bm+SOZrNrRcL0BTOx1pMlojyYkC/ll5Pp/EL8toioPaKJc/t+cCMj5PFdyWrCL6DbqckLPwee7bpNQXpfM3mLhvjdOKI0yPxOnAroQP4WPS78Lfk6hhjrnMPz+77Z2PkIvKtCLwKBgQDndQcLostAjeGRKWXFWhEEZQXyBT8iLMRY0nt1el2XFTrNHwig0rOKeznKf5VgbGVyifpu4u2hPyM2dxHACeZaeMcgu+nZuLrOVjptlhb4IbYUikynl7wqHb727Fp6mOgc9xtAhRfwjTGfjlPvTdhjwZMZn5rFbooiNWElFufWkQKBgBpeP7RqJVYqJR9LdE09kjyAtA8K24EDFSe6PgRIIqrgt3tTS9CkrnpaITqrorjmk/qus6+CRcRWDPWMLMOOPSKZlLBsR+bUg66Q13MUWD1SAgVndmqTxxDtDIku42RmDLNK4Vz1ciYhL8vv+NTkniQ4CzwNvvGfR+FnZL+/GM3zAoGAIVdXxSQI28N6RqufngA7p1/ScdjEJMwGM3bTQOKM/upYklIv/A5YDehRJ85PSfLFx/W7I5VTtmn4ijgvZgCg8KIYL4El+6Bk5DmTChqgGBrYIDrEjxemnTP5XnDjFn9HH5cuDlRci9V3+N6cNrbPdboeDOMOo3QNxSPoao3L1zE=";

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0")
            .withDatabaseName("ggadmin")
            .withUsername("root")
            .withPassword("smoke")
            .withCopyToContainer(MountableFile.forHostPath(sqlSeedFile()),
                    "/docker-entrypoint-initdb.d/01-eladmin.sql");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    /** surefire 的工作目录是模块目录，IDE 中可能是仓库根目录，兼容两种运行方式。 */
    private static Path sqlSeedFile() {
        Path[] candidates = {
                Paths.get("..", "..", "eladmin-compose", "eladmin.sql"),
                Paths.get("..", "eladmin-compose", "eladmin.sql"),
                Paths.get("eladmin-compose", "eladmin.sql")
        };
        for (Path candidate : candidates) {
            Path path = candidate.toAbsolutePath().normalize();
            if (Files.isRegularFile(path)) {
                return path;
            }
        }
        throw new IllegalStateException("找不到初始化 SQL eladmin.sql（应位于仓库 eladmin-compose/ 目录），当前工作目录: "
                + Paths.get("").toAbsolutePath().normalize());
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        // druid-spring-boot-starter 绑定的是 spring.datasource.druid.*（不是 spring.datasource.*）
        registry.add("spring.datasource.druid.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.druid.username", () -> MYSQL.getUsername());
        registry.add("spring.datasource.druid.password", () -> MYSQL.getPassword());
        registry.add("spring.datasource.druid.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        registry.add("spring.redis.host", REDIS::getHost);
        registry.add("spring.redis.port", () -> REDIS.getFirstMappedPort());
        registry.add("spring.redis.password", () -> "");
        registry.add("jwt.base64-secret", () -> TEST_JWT_SECRET);
        // 与 application.yml 中 @Value("${rsa.private_key:}") 的键名保持一致
        registry.add("rsa.private_key", () -> TEST_RSA_PRIVATE_KEY);
        // 生产配置默认不留 S3 凭据，但 AmzS3Config 启动即构建 S3Client，需注入一次性测试值
        registry.add("amz.s3.accessKey", () -> "smoke-access-key");
        registry.add("amz.s3.secretKey", () -> "smoke-secret-key");
        registry.add("file.path", () -> "target/smoke/file/");
        registry.add("file.avatar", () -> "target/smoke/avatar/");
    }

    @LocalServerPort
    int port;

    @Autowired
    TestRestTemplate restTemplate;

    @Test
    void contextStartsAndServesAnonymousEndpoints() {
        ResponseEntity<String> code = restTemplate.getForEntity(
                "http://localhost:" + port + "/auth/code", String.class);
        assertThat(code.getStatusCode().is2xxSuccessful()).isTrue();
    }
}
