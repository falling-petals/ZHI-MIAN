# 智面开发指引

## 结构与入口

- `backend/` 是 Java 21 / Spring Boot 3.4.4 API；入口为 `com.qtech.zhimian.ZhimianApplication`。业务按 `auth`、`resume`、`job`、`analysis`、`interview` 分包，Web 层位于各包的 `web/`，持久化使用 MyBatis-Plus Mapper。
- `frontend/` 是 Vue 3 / Vite 单页应用；`src/main.ts` 注册 Pinia 和 Vue Router，HTTP 客户端在 `src/api/http.ts`，路由守卫在 `src/router/index.ts`。前端 API 默认请求 `/api`，用 `VITE_API_BASE_URL` 覆盖。
- AI 输出必须走 `StructuredAiClient` 的 DTO + Jakarta Validation 流程；不要把自由格式 Markdown 直接持久化。`demo` profile 用 `DemoStructuredAiClient` 和固定岗位样本，不调用 DashScope。

## 安装、运行与验证

- 初次或清理后的前端环境先执行 `npm --prefix frontend ci`；依赖目录不提交。
- 后端全量测试：`mvn -f backend/pom.xml test`；单类测试：`mvn -f backend/pom.xml -Dtest=ClassName test`。
- 前端测试：`npm --prefix frontend run test`；构建同时执行 Vue 类型检查：`npm --prefix frontend run build`。
- 本地启动：后端 `mvn -f backend/pom.xml spring-boot:run`，前端 `npm --prefix frontend run dev`。前端默认地址为 `http://localhost:5173`。
- 演示模式不需要 AI 密钥：设置至少 32 字节的 `ZHIMIAN_JWT_SECRET` 后执行 `mvn -f backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=demo"`。

## 数据库与配置

- 项目禁用了 Flyway；MySQL schema 必须手动按顺序执行 `docs/sql/init-schema.sql`，再执行 `docs/sql/` 中后续 SQL（当前含 `add-job-research-log.sql`）。不要新建 Flyway migration 后假定会自动执行。
- `docker compose up -d` 启动 MySQL 8.4；默认库/用户/密码是 `zhimian` / `zhimian` / `zhimian_dev`。端口用 `MYSQL_PORT` 覆盖；数据源可用 `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD` 覆盖。
- 常规测试 profile 会排除数据源和 DashScope 自动配置，不能据此推断真实 MySQL 或 AI 联通性。Docker E2E 仅在 Docker 可用且 `ZHIMIAN_RUN_DOCKER_E2E=true` 时运行：`mvn -f backend/pom.xml -Dtest=E2eWorkflowIntegrationTest test`。
- 默认岗位搜索 provider 是 `fixed`。真实授权搜索使用 `ZHIMIAN_SEARCH_PROVIDER=authorized-api` 及 `JOB_SEARCH_API_BASE_URL`、`JOB_SEARCH_API_KEY`、`JOB_SEARCH_ALLOWED_DOMAINS`；仅允许配置域名的 HTTPS 公开来源。
- 不提交 `DASHSCOPE_API_KEY`、`ZHIMIAN_JWT_SECRET`、搜索 API 密钥、真实简历或本地 `application-local.yml`。

## 修改约束

- `frontend/tsconfig.tsbuildinfo`、`frontend/node_modules/`、`frontend/dist/`、`backend/target/` 都是派生物，不要提交。
- 若修改请求/响应、认证或数据库行为，同时更新对应后端测试；若改 Vue 交互，至少运行前端测试和构建。
