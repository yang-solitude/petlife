# 宠友生活 · 宠物服务预约与门店经营系统

面向个体宠物服务商户的全栈应用，连接顾客预约与店长履约，覆盖宠物档案、连续时段预约、优惠券、订单支付核销、评价与实时咨询。

围绕容量竞争、重复请求和订单状态一致性，使用 MySQL 事务与约束实现业务闭环；Redis 加速公开查询，WebSocket 支持顾客与店长实时沟通。

[业务闭环](#业务闭环) · [工程亮点](#工程亮点) · [技术架构](#技术架构) · [验证与证据](#验证与证据) · [快速开始](#快速开始) · [完整文档](docs/README.md)

> 当前为单店、单经营者的学习演示项目。支付与退款使用 dev/test 本地模拟适配器，不涉及真实资金；Docker 配置已提供，真实容器启动仍待验证。

## 业务闭环

```mermaid
flowchart LR
    A[选择服务与宠物] --> B[选择连续可约时段]
    B --> C[报价 / 选券 / 下单占位]
    C --> D[模拟支付]
    D --> E[到店核销]
    E --> F[完成服务 / 顾客评价]
    C --> G[超时关单 / 释放名额]
    D --> H[规则内取消 / 模拟退款]
```

| 顾客端 | 店长工作台 |
| --- | --- |
| 宠物档案、服务浏览、可约时段、报价与优惠券 | 门店资料、营业时间、服务分类与上下架 |
| 下单、模拟支付、取消与订单时间线 | 排班容量、核销、完成服务、异常取消 |
| 服务评价、历史订单、文字咨询 | 评价可见性管理、经营统计、顾客咨询 |

推荐演示：顾客创建宠物、预约并模拟支付，再切换店长查看订单；核销在合法时间窗内进行。随后展示双方聊天、已读与断线补拉。步骤见[预约与经营闭环](docs/11-booking-and-operations.md)。

## 工程亮点

| 工程问题 | 实现方式 | 源码与设计 |
| --- | --- | --- |
| 多人竞争同一预约容量 | 按 30 分钟连续时间片占用资源，数据库条件更新与事务保证任一片失败整体回滚 | [预约服务](petlife-server/src/main/java/com/petlife/booking/impl/BookingServiceImpl.java)、[预约 SQL](petlife-server/src/main/resources/mapper/BookingMapper.xml) |
| 重试、重复付款和取消竞争 | 幂等键、唯一约束、状态校验与有界完整事务重试；订单、名额、券及本地模拟付款在事务内处理 | [订单服务](petlife-server/src/main/java/com/petlife/order/impl/OrderServiceImpl.java)、[一致性规则](docs/02-business-rules-and-consistency.md) |
| 服务变更影响历史订单 | 下单保存服务、宠物、价格和券快照；履约与统计按订单事实处理 | [数据库设计](docs/04-database-design.md) |
| 数据更新后缓存失效失败 | 门店与目录采用 Cache Aside、TTL 抖动、空值缓存；事务记录失效任务，提交后删除，失败定时重试 | [目录服务](petlife-server/src/main/java/com/petlife/catalog/impl/CatalogServiceImpl.java)、[缓存设计](docs/13-public-redis-cache.md) |
| 旧请求回填已隐藏评价 | 评价变更在同一 MySQL 事务递增版本，分页和评分使用版本缓存键；在途请求仍可能返回旧版 | [版本 SQL](petlife-server/src/main/resources/mapper/PublicCacheMapper.xml)、[缓存验证](docs/13-public-redis-cache.md) |
| 聊天断线、重发和多端连接 | 消息先入库再确认与推送，递增序号与客户端消息编号支持去重补拉；已读游标单调前进，有界队列限制积压 | [连接管理](petlife-server/src/main/java/com/petlife/chat/ChatConnections.java)、[聊天协议](docs/12-chat.md) |

容量、权限、优惠券和订单状态始终以 MySQL 为准。公开缓存允许短时陈旧，Redis 不可用时查询回源。聊天使用短期一次性票据、Origin 与资源归属校验，连接和票据保存在单进程中。

## 技术架构

```mermaid
flowchart TD
    Web[Vue 顾客端 / 店长工作台] -->|REST / WebSocket| API[Spring Boot / Security / JWT]
    API --> Services[身份 / 宠物 / 预约 / 订单 / 券 / 评价 / 咨询]
    Services --> Mapper[MyBatis-Plus / Mapper XML]
    Mapper --> DB[(MySQL：业务数据与事务)]
    Services --> Cache[(Redis：公开查询缓存)]
    Services --> Files[本地文件存储适配器]
    Services --> Pay[dev/test 模拟支付适配器]
    Jobs[定时任务：关单 / 核对 / 失效重试] --> Services
```

| 层次 | 技术 |
| --- | --- |
| 前端 | Vue 3、TypeScript、Vite、Pinia、Vue Router、Element Plus |
| 后端 | Java 17、Spring Boot 3.5.7、Spring Security、JWT |
| 持久化 | MySQL 8、MyBatis-Plus 3.5.14、Mapper XML、Flyway |
| 缓存与通信 | Spring Data Redis / Lettuce、Spring WebSocket |
| 工程工具 | Maven Wrapper、OpenAPI、Docker Compose、GitHub Actions 配置 |

采用按业务拆分的模块化单体：当前单店规模下，将订单、容量和券保持在同一数据库事务内。多实例聊天需要另行设计连接路由与消息转发。

## 验证与证据

以下为已有报告中的历史检查。本次文档整理未重新执行应用测试，历史结果不代表当前版本完整验收。

| 检查范围 | 已有记录与边界 | 证据 |
| --- | --- | --- |
| 预约、订单与优惠券 | 真实 MySQL 回归覆盖容量竞争、回滚、幂等、支付取消竞争和 HTTP 闭环；不是生产压测 | [后端报告](docs/09-delivery-and-test-report.md) |
| 实时咨询 | MySQL / HTTP / WebSocket 测试覆盖幂等、权限、序号、未读与离线补拉；慢连接压力待验证 | [聊天报告](docs/12-chat.md) |
| 公开缓存 | 历史 39 项回归无失败、无跳过，含 5 项真实 Redis 测试；实测 Redis 3.2.100，不等同 Redis 7 | [缓存报告](docs/13-public-redis-cache.md) |
| 后续回归 | 2026-11-28：53 项发现，17 项通过，36 项集成测试跳过；前端测试与构建通过 | [后续检查](docs/15-ci-container-chat-followup.md) |
| CI 与 Docker | 已提供集成、构建、容器冒烟工作流及启动脚本；未提供远端 CI 通过证据，真实容器待验证 | [CI 配置](.github/workflows/ci.yml)、[Docker 说明](docs/16-docker-one-click.md) |

```powershell
# 单元测试；数据库集成测试默认跳过
./mvnw.cmd test
# 仅使用专用 petlife_test 库；会清理测试夹具
./scripts/test.ps1 -Integration -EnvFile .env.test
# 按缓存文档准备专用 Redis 后执行
./scripts/test.ps1 -Integration -Redis -EnvFile .env.test
npm --prefix petlife-web test
npm --prefix petlife-web run build
```

## 快速开始

### Docker 本地演示

安装并启动 Docker Desktop（Linux 容器、Compose v2），在 Windows 仓库根目录运行：

```powershell
./start-docker.bat
```

脚本成功后访问 [http://localhost:8088](http://localhost:8088)。首次在 `deploy/.env.local` 生成独立密码：店长 `owner` 使用 `OWNER_PASSWORD`，顾客 `user_a` / `user_b` 使用 `DEMO_USER_PASSWORD`。用本地编辑器查看，不上传该文件。

```powershell
./stop-docker.bat             # 停止并保留数据
./start-docker.bat -Rebuild   # 修改代码后重新构建
```

使用独立数据卷，不自动导入宿主数据库；不要使用 `down -v` 删除数据。此路径已完成脚本模拟检查，真实构建与启动待验证。详见 [Docker 一键启动](docs/16-docker-one-click.md)。

### 本机开发

准备 JDK 17、MySQL 8、Node.js / npm。开发配置默认开启 Redis，需配置 Redis，或显式设置 `CACHE_ENABLED=false`。Maven 使用仓库 Wrapper。

1. 创建空数据库 `petlife`，配置专用账号；Flyway 在启动时建表。
2. 首次将 `.env.example` 复制为 `.env`；已有文件直接编辑。填写数据库连接、`JWT_SECRET`、`VERIFICATION_ENCRYPTION_KEY` 和演示账号密码。密钥格式见[运行指南](docs/08-running-and-verification.md)。
3. 初始化并启动后端：

```powershell
./scripts/run.ps1 -Initialize -Demo
```

初始化后停止进程，日常使用 `./scripts/run.ps1`。`-Demo` 会补充演示数据与排班，不应持续用于真实经营数据。

4. 另一终端启动前端：

```powershell
npm --prefix petlife-web ci
npm --prefix petlife-web run dev
```

访问 [顾客端与店长工作台](http://localhost:5173)、[健康检查](http://localhost:8080/actuator/health)、[Swagger UI](http://localhost:8080/swagger-ui.html)。账号同上，密码来自本机配置，没有通用演示密码。

## 源码与文档导航

```text
petlife-common/                    通用响应与错误定义
petlife-server/src/main/java/      按业务划分的 Controller / Service / Mapper
petlife-server/src/main/resources/
  mapper/                         查询、条件更新与锁相关 SQL
  db/migration/                   Flyway 数据库迁移
petlife-server/src/test/           单元及 MySQL / Redis / WebSocket 集成测试
petlife-web/                      Vue 顾客端与店长工作台
scripts/                          初始化、运行、测试与 Docker 脚本
deploy/                           Dockerfile、Compose 与 Nginx 配置
docs/                             需求、设计、运行与验证报告
```

[需求与权限](docs/01-requirements-and-permissions.md) · [数据库设计](docs/04-database-design.md) · [接口契约](docs/05-api-contract.md) · [HTTP 示例](docs/api-examples.http) · [前端说明](docs/10-frontend-delivery.md) · [订单查询优化](docs/14-order-list-review-batch.md) · [完整索引](docs/README.md) · [原运行说明](PROJECT_GUIDE.md)

## 当前边界

单店、单经营者、每单一宠一服务，固定上海时区和共享预约资源池。尚未接入第三方支付、短信、员工排班、多商户与跨实例聊天；尚无生产容量、QPS / P95、备份恢复演练及真实 Redis 7 / 容器验收结论。后续优先补齐部署与回归证据，再按业务规模扩展。
