# ggadmin

基于 [eladmin](https://github.com/elunez/eladmin) 定制的前后端分离管理系统。

- **后端**：Spring Boot 2.7.18 / JPA / Spring Security / Druid / Quartz / Redis(Redisson)，JDK 17，Maven 多模块
- **前端**：Vue 3 + Vite + Pinia + Element Plus（Node >= 20）
- **存储**：MySQL 8 + Redis 7 + S3 兼容对象存储（RustFS）
- **部署**：Docker Compose 一键部署，nginx 托管前端并反代后端

## 目录结构

```
eladmin-back/            后端（Maven 多模块：eladmin-server 为运行入口，
                         common/system/gen/quartz/tools 为依赖模块）
eladmin-web/             前端（Vite 开发端口 8013，构建产物 dist/）
eladmin-compose/         Docker 部署全套（compose/nginx/密钥/初始化 SQL）
devstart.sh              本地一键启动/停止前后端
clean-package.sh         一键打包前后端并同步到 eladmin-compose/
```

## 本地开发

前置条件：JDK 17、Maven、Node >= 20、本机 MySQL(3306) 与 Redis(6379)，且已执行 `eladmin-compose/eladmin.sql` 初始化库 `ggadmin`。

```bash
./devstart.sh                 # 同时启动后端 :8000 与前端 :8013
./devstart.sh --backend-only  # 仅后端
./devstart.sh --frontend-only # 仅前端
./devstart.sh --open          # 允许 Vite 自动打开浏览器
./devstart.sh stop            # 停止
```

凭据不写进脚本，通过环境变量注入，来源优先级：**命令行显式导出 > `devstart.local.env` > `eladmin-compose/.env`**。

- `devstart.local.env`（已 gitignore，模板 `devstart.local.env.example`）：本地 DB/Redis 连接参数，如 `DB_PWD`；
- `eladmin-compose/.env`（已 gitignore）：提供 JWT 签名密钥、RSA 私钥等与前端配对的值；
- 后端 `application-dev.yml` 通过 `${DB_PWD:}` 等占位符读取，缺失必需变量时脚本会拒绝启动。

前端「服务监控 → SQL监控」（`/monitor/druid`）内嵌 Druid 控制台，本地默认开启，账号密码与本地 MySQL 一致（`DB_USER` / `DB_PWD`）。

## 测试

后端测试必须用 JDK 17（Lombok 1.18.30 不兼容更高版本 JDK），前端需 Node >= 20：

```bash
cd eladmin-back && mvn -B verify                 # 全模块单元测试；有 Docker 时额外跑 testcontainers 冒烟测试
cd eladmin-web  && npm ci && npm run lint && npm test && npm run build:prod
```

- 后端默认开启测试；打包发布时用 `-DskipTests` 关闭（见 `clean-package.sh`）。`SmokeBootApplicationTests` 在无 Docker 环境下自动跳过，不会让本地构建失败。
- 前端测试基于 Vitest + jsdom，用例位于 `src/utils/*.test.js`，`npm run test:watch` 可进入监听模式。

## 密钥管理

所有密钥由 `eladmin-compose/generate-secrets.sh` 一键生成并写入 `eladmin-compose/.env`（权限 600、已 gitignore）：

| 变量 | 用途 |
| --- | --- |
| `DB_PWD` | MySQL root 口令（docker 与本地监控台共用） |
| `REDIS_PWD` | Redis requirepass |
| `RUSTFS_ACCESS_KEY` / `RUSTFS_SECRET_KEY` | S3 兼容存储凭据 |
| `JWT_BASE64_SECRET` | JWT 签名密钥（轮换会踢掉所有在线会话） |
| `RSA_PRIVATE_KEY` | 密码加密传输私钥，与前端源码内置公钥配对，轮换后须重新构建前端 dist |
| `ADMIN_INIT_PWD` | admin 初始密码（33 位随机值），首次登录改密后建议删除该行 |
| `ADMIN_SEED_BCRYPT` | 初始密码哈希，必须与 `eladmin.sql` 中 admin 行同值，否则不会触发强制改密引导 |
| `DRUID_STAT_VIEW_ENABLED` | 生产环境 Druid 监控台开关（默认 false） |

可选变量：`SMTP_CREDENTIAL_KEY` / `ALIPAY_CREDENTIAL_KEY`（启用邮件或支付宝功能前必须配置，见 `eladmin-back/README.md`）。

轮换密钥：`./generate-secrets.sh --force`（详见脚本内说明）。轮换会同步重写 `eladmin.sql` 中的 admin 种子哈希；已有数据库卷不会重跑初始化 SQL，需按新种子重新初始化数据卷。

## 打包与部署

```bash
./clean-package.sh   # 构建后端 jar/lib 与前端 dist，校验后原子替换到 eladmin-compose/
```

产物（`eladmin-server.jar`、`lib/`、`dist/`）已 gitignore。将整个 `eladmin-compose/` 目录拷贝到服务器（**注意包含 `.env` 等点文件**），三个产物就位后启动：

```bash
cd eladmin-compose && docker compose up -d
```

- 唯一对外端口：nginx **59981**（防火墙/安全组需放行）；MySQL/Redis/RustFS 均只在容器网络内
- `eladmin.sql` 仅在数据卷首次创建时自动执行；已有旧数据卷时初始化 SQL 与新种子哈希不生效
- 三个产物必须在 `docker compose up` 前就位，否则 bind mount 会创建同名目录导致后端启动失败
- 更新 jar 后执行 `docker compose restart backend` 使 bind mount 的新产物生效；若改了 `.env` 中的变量（如 `ADMIN_SEED_BCRYPT`），需执行 `docker compose up -d --force-recreate backend` 才会重新注入
- 首次登录使用 `.env` 中的 `ADMIN_INIT_PWD`，完成强制改密后建议删除该行

## CI / CD 与发布

- `.github/workflows/ci.yml`：push 与 PR 触发。后端 JDK 17 跑全模块测试（CI 有 Docker，会执行完整启动冒烟测试），前端 Node 20 跑 lint、Vitest 与生产构建；失败时上传测试报告。`main` 分支成功构建后还会上传 `backend-dist` / `frontend-dist` 两个可下载产物（保留 7 天）。
- `.github/workflows/release.yml`：推送 `v*` 标签（或在 Actions 手动触发并填写版本号）时，跳过测试快速构建，校验后端为瘦 jar、前端产物完整，然后组装 `ggadmin-<版本>.tar.gz`（含 jar、`lib/`、`dist/`、compose/nginx/SQL/`.env.example`/密钥生成脚本及 README）并生成 SHA256 校验文件，作为 GitHub Release 附件发布，同时上传为工作流产物。发布包**不含 `.env`**，首次部署需先在服务器生成密钥。

发布步骤：

```bash
git tag v3.2.0 && git push origin v3.2.0
```

## 更多文档

- 后端模块说明、SMTP/支付宝凭据、代码生成：`eladmin-back/README.md`
- 前端说明：`eladmin-web/README.md`
