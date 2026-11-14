# 后端运行与验证（第二、三阶段）

本页对应已实现后端；01～07 是设计契约和阶段计划，实际执行结果见 09，前端启动和构建见 10。

## 环境与配置

需要 JDK 17、MySQL 8.0.16+（建议 8.0 最新修订版）、可选 Redis 7。仓库使用 Maven Wrapper 3.9.14。API 默认 8080，时区 Asia/Shanghai，数据库会话固定 +08:00。开发环境配置集中在 `petlife-server/src/main/resources/application-dev.yml`，写法类似参考项目的 `application-dev.yml`；`.env` 中的同名变量可以覆盖配置文件值。

```powershell
Copy-Item .env.example .env
# 编辑 .env 的数据库凭据、密钥、OWNER_PASSWORD、DEMO_USER_PASSWORD。
# 在 PowerShell 生成密钥示例（只输出到当前本地会话，勿提交）：
[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
```

JWT_SECRET 使用至少 32 字节随机字符串，VERIFICATION_ENCRYPTION_KEY 使用 32 随机字节的 Base64。更换核销加密密钥后，旧订单核销凭证将无法解密，需妥善保管。配置不允许缺省为可猜测生产密钥。`.env` 由脚本读取，不会自动由 Spring 读取。

可使用自己管理的 MySQL：创建 `petlife` 和独立的 `petlife_test` 空库，授予专用账号访问权限；Flyway 自动运行 V1 核心表和 V2 优惠券/缓存迁移。应用不会自动创建数据库。测试账号需要在 petlife_test 创建/删除测试触发器的权限。不要把真实业务库用于集成测试。

有 Docker 时，在根目录设置 `.env` 中 DB_PASSWORD 和 MYSQL_ROOT_PASSWORD 后：

```powershell
docker compose --env-file .env -f deploy/compose.yml up -d
```

Compose 默认开放 3306/6379，已有服务占用时先调整映射与 DB_URL/REDIS_PORT；不停止已有服务。Redis 仅供本地开发，勿直接暴露公网。

## 初始化与启动

首次运行，显式创建单店/经营者，并可选择开发演示数据：

```powershell
./scripts/run.ps1 -Initialize -Demo
```

经营者用户名默认 owner，密码来自 OWNER_PASSWORD；演示顾客 user_a、user_b 密码来自 DEMO_USER_PASSWORD。也可以直接在 `application-dev.yml` 中填写 `owner-password` 和 `demo-user-password`。初始化不覆盖已有账号密码或店主；正常运行不带初始化开关：

```powershell
./scripts/run.ps1
# 或先加载环境变量，再：
./mvnw.cmd -DskipTests package
java -Duser.timezone=Asia/Shanghai -jar petlife-server/target/petlife-server-0.1.0-SNAPSHOT.jar
```

Linux/macOS 使用 `./mvnw`，手动导出环境变量后运行 jar。非 dev 演示功能关闭；当前仅实现 dev/test 的 mock 支付，其他 profile/支付模式启动失败，不能当作真实支付网关。

演示数据包括一家门店、顾客猫狗档案、30/60/90 分钟服务、当前未来 14 天 08:00～22:00 名额、满100减20券。`-Demo` 会开放预约并补充未来排班，已有名额不重置。不要在日常运行持续开启该开关。首次初始化不带 Demo 时门店默认 PAUSED，经营者需配置营业时间、服务、容量再开店。

- 存活与数据库健康：[health](http://localhost:8080/actuator/health)
- 开发接口文档：[Swagger UI](http://localhost:8080/swagger-ui.html)
- OpenAPI JSON：[api-docs](http://localhost:8080/v3/api-docs)
- 上传默认 `./uploads`，通过资源接口访问；不返回磁盘路径。

## 验证方式

```powershell
./mvnw.cmd test
# 默认只执行规则单元测试，真实数据库集成测试明确显示 skipped。
# 将独立测试连接写到 .env.test（已被忽略），再：
./scripts/test.ps1 -Integration -EnvFile .env.test
```

集成测试需要 DB_URL 的数据库名严格为 petlife_test；启动前先校验，再执行迁移和初始化。测试会清理**该专用库**的订单/付款/评价等夹具，不得保存业务数据。测试初始化 owner/user_a/user_b，密码为测试类公开的固定测试值，仅此隔离库使用。BackendIntegrationTest 用真实 MySQL 和独立线程/连接；CacheIntegrationTest 用真实 MySQL 持久化任务，注入 Redis 故障模拟和恢复；没有用 H2 代替 MySQL。

HTTP 手工验证见 [api-examples.http](api-examples.http)，按 05 的接口获取宠物、服务版本和可约开始时间，再报价/下单。每次新业务生成 UUID，超时重试复用原 Idempotency-Key。核销只在开始前30分钟至开始后15分钟合法，无法为了演示任意核销未来订单；自动测试通过私有夹具调整时间，无生产修改时间接口。

## 已实现的事务与失败策略

账号 CRUD 使用 MyBatis-Plus；容量、订单等涉及锁的操作使用同一数据源的显式 JDBC 绑定参数 SQL 和短事务。事务服务对死锁/锁超时最多完整重试两次。数据库生成单店/店主唯一约束、金额/状态组合 CHECK、券库存和唯一领取约束。订单保存服务/宠物/店铺/券快照。

每分钟回收过期未支付和爽约订单；接口也校验期限，过期清理提交后再返回409。模拟付款/退款、订单、名额和券在同一数据库事务中提交。真实支付将来需升级补偿/对账，不能直接换网络调用。

CACHE_ENABLED=true 启用公开资料/营业时间、服务目录与详情、公开评价和评分缓存，dev现默认开启。TTL抖动、空值短缓存、MySQL回退；修改目录同事务写失效任务，提交后删除，失败每分钟重试。评价新增、隐藏和恢复同事务递增数据库版本，切换分页与评分缓存键。容量、权限和订单不依赖Redis。服务列表筛选基于缓存目录，公共缓存存在短时陈旧，交易仍查库校验服务版本和价格。真实Redis测试与配置见[13](13-public-redis-cache.md)。

每天03:00核对容量、订单/财务、券关联，只报警不自动覆盖计数；清理一天前未绑定的图片记录和文件。异常可通过 traceId 与状态/经营日志定位。

## 当前边界

仅一位经营者，无员工/平台/商家入驻；每单一宠一服务、30分钟片、固定上海时区。已完成订单不释放原预约片；爽约释放但不退款/退已用券。经营者可治理评价，但不能修改原文评分或代用户评价。

当前 JDK 内置 ImageIO 支持 JPEG/PNG；WebP 仅在存在相应解码器时接受，否则返回格式错误，不假装支持。独立文件存储失败不会当作上传成功；进程崩溃恰好发生在落盘后、记录提交前仍可能留下无记录文件，暂需人工核对 uploads（不自动扫描删除未知文件）。首次初始化命令会启动应用，初始化完成后 Ctrl+C，再正常启动即可。
