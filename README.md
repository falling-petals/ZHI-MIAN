# 智面

智面是一个面向校园求职场景的岗位洞察、简历优化与文字模拟面试平台。系统以受限岗位调研工具获取公开职位描述，生成结构化市场洞察，再将其用于简历诊断和模拟面试。

## 前置条件

- Java 21
- Node.js 22
- Docker Desktop（本地 MySQL 和完整端到端验证需要）
- Maven 3.9+ 与 npm

## Docker 全栈部署

Docker Compose 会启动三个服务：Nginx 托管的 Vue 前端、Spring Boot 后端和 MySQL 8.4。基础配置只向宿主机开放前端端口，浏览器请求的 `/api` 由 Nginx 转发到后端。

### 准备环境变量

复制环境变量模板：

```powershell
Copy-Item .env.example .env
```

Linux 或 macOS 使用：

```bash
cp .env.example .env
```

启动前至少修改以下值：

- `MYSQL_PASSWORD`
- `MYSQL_ROOT_PASSWORD`
- `ZHIMIAN_JWT_SECRET`，必须不少于 32 字节

模板默认使用 `SPRING_PROFILES_ACTIVE=demo`，不需要 DashScope Key。使用真实 AI 时改为 `prod`，并配置 `DASHSCOPE_API_KEY`、模型和可选的岗位搜索参数。

### 服务器部署

```bash
docker compose up -d --build
docker compose ps
```

后端镜像的 Maven 构建使用项目内 `backend/docker/maven-settings.xml` 配置的阿里云公共镜像，不会修改宿主机 Maven 设置。

默认访问地址为 `http://服务器地址`，可通过 `.env` 中的 `FRONTEND_PORT` 修改宿主机端口。服务器 HTTPS 应由宿主机 Nginx、Caddy 或云负载均衡负责，容器内部保持 HTTP。

基础部署不会开放宿主机 `8080` 和 `3306`。

### 本机完整部署与调试端口

需要直接访问后端或 MySQL 时，叠加本地覆盖文件：

```powershell
docker compose -f docker-compose.yml -f docker-compose.local.yml up -d --build
```

默认端口为：

- 前端：`http://localhost:80`
- 后端：`http://localhost:8080`
- MySQL：`localhost:3306`

可通过 `FRONTEND_PORT`、`BACKEND_PORT` 和 `MYSQL_PORT` 覆盖宿主机端口。

### 日志、重建与停止

```powershell
# 查看状态和最近日志
docker compose ps
docker compose logs --tail 200

# 持续查看后端日志
docker compose logs -f backend

# 重新构建并启动
docker compose up -d --build

# 停止并删除容器和网络，保留 MySQL 数据
docker compose down
```

只有确定要清空全部数据库数据时才执行：

```powershell
docker compose down -v
```

`-v` 会永久删除 Compose 的 MySQL 数据卷。

### 数据库初始化与升级

新 MySQL 数据卷第一次启动时会自动执行 `docs/sql/init-schema.sql`。该文件包含当前版本所需的完整 12 张表，不需要再执行历史增量脚本。

MySQL 官方镜像不会对已有数据卷重复运行初始化脚本。项目仍然禁用 Flyway；旧数据库必须根据当前已有表结构，按 `docs/sql/` 各增量脚本顶部标注的依赖顺序手工升级。不要对已经使用完整 `init-schema.sql` 初始化的新数据库再次运行增量脚本。

## 原生本地开发

1. 使用本地覆盖配置启动并开放 MySQL：

```powershell
docker compose -f docker-compose.yml -f docker-compose.local.yml up -d mysql
```

   新数据卷会自动执行完整 `init-schema.sql`；已有数据卷仍需按上一节说明手工升级。若本机 3306 已占用，在 `.env` 中设置 `MYSQL_PORT`。
2. 设置 JWT 密钥。生产、演示和非 `local`/`test` profile 必须提供至少 32 字节的 `ZHIMIAN_JWT_SECRET`。
3. 可选设置 AI 环境变量；岗位搜索参数见下一节：

```powershell
$env:ZHIMIAN_JWT_SECRET = "replace-with-a-secret-at-least-32-bytes"
$env:DASHSCOPE_API_KEY = "your-dashscope-key"
$env:ZHIMIAN_AI_MODEL = "qwen-plus"
```

### 岗位搜索 Provider

`ZHIMIAN_SEARCH_PROVIDER` 支持以下两种值：

| 值 | 用途 | 需要的配置 |
| --- | --- | --- |
| `fixed` | 使用项目内置的 3 条演示岗位，不访问外网 | 无 |
| `tavily` | 直接调用 Tavily Search API 搜索公开网页 | `JOB_SEARCH_API_KEY`、`JOB_SEARCH_ALLOWED_DOMAINS` |

默认和演示环境建议使用 `fixed`。需要真实公开网页搜索时使用 `tavily`。

#### Tavily 公开网页搜索

先访问 [Tavily 控制台](https://app.tavily.com/home) 注册或登录并获取 API Key，然后将它配置为 `JOB_SEARCH_API_KEY`。

设置 `zhimian.search.provider=tavily` 后，系统会根据目标岗位、城市和关键词调用 Tavily Search API，并将 `JOB_SEARCH_ALLOWED_DOMAINS` 同时传为 Tavily 的 `include_domains` 与本地访问白名单：

```powershell
$env:ZHIMIAN_SEARCH_PROVIDER = "tavily"
$env:JOB_SEARCH_API_KEY = "tvly-your-key"
$env:JOB_SEARCH_ALLOWED_DOMAINS = "zhipin.com,liepin.com,jobs.51job.com"
```

`JOB_SEARCH_ALLOWED_DOMAINS` 填写的是域名范围，不是具体岗位网址，不包含协议、路径或完整职位链接。具体岗位 URL 来自 Tavily 返回的搜索结果；后端只接受白名单域名及其子域名下的 HTTPS URL，并在读取岗位详情前再次校验。系统不会绕过登录、反爬或付费墙，因此目标详情页必须能够被服务器公开访问。`fixed` 模式不调用 Tavily，使用项目内置的演示岗位网址。

启动后端：

```powershell
mvn -f backend/pom.xml spring-boot:run
```

启动前端：

```powershell
npm --prefix frontend run dev
```

默认访问地址为 `http://localhost:5173`。后端默认连接 `jdbc:mysql://localhost:3306/zhimian`，可通过 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD` 覆盖。

## 离线演示

使用 `demo` profile 会固定岗位搜索为内置样本，并以 `DemoStructuredAiClient` 返回受 DTO 校验的结构化数据，不需要 DashScope 密钥：

```powershell
$env:ZHIMIAN_JWT_SECRET = "replace-with-a-secret-at-least-32-bytes"
mvn -f backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=demo"
```

演示 profile 仍需要已按上述步骤初始化的 MySQL，因为它演示真实的账户、简历、调研、诊断和面试数据流。

## 验证

```powershell
mvn -f backend/pom.xml test
npm --prefix frontend run test
npm --prefix frontend run build
```

完整 HTTP + MySQL 集成测试需要 Docker，并显式开启：

```powershell
$env:ZHIMIAN_RUN_DOCKER_E2E = "true"
mvn -f backend/pom.xml -Dtest=E2eWorkflowIntegrationTest test
```

该测试使用 Testcontainers 启动临时 MySQL 并手动加载建表 SQL；常规测试不会依赖 Docker。

## 对话运行恢复语义

对话调度以稳定的 `runId` 提供 at-least-once（至少一次）恢复，而不是 exactly-once（恰好一次）执行。相同幂等键的重试会恢复同一个 `runId`；租约 token 和逐事件 ownership 校验阻止过期 worker 继续写入，但租约到期后的恢复可能重新执行尚未完成的 Agent 或工具步骤。因此工具调用和结构化业务结果必须以稳定 `runId` 作为幂等边界，避免重复业务记录。

## 安全规则

不要提交 `DASHSCOPE_API_KEY`、`ZHIMIAN_JWT_SECRET`、授权搜索 API 密钥或任何真实简历。使用环境变量或本地未跟踪的配置文件保存密钥。
