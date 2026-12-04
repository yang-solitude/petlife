# 公开资料、服务目录和评价缓存

当前使用 Spring Data Redis / Lettuce，开发配置默认 `CACHE_ENABLED=true`；可通过环境变量设为 false。Redis不可用时查询回退MySQL，业务仍可运行，但会增加连接等待和告警日志。日常运行需要启动Redis并配置`REDIS_HOST/REDIS_PORT/REDIS_PASSWORD`，测试时临时启动的Redis不会作为常驻服务保留。

| 数据 | Redis键 | TTL | 更新方式 |
|---|---|---|---|
| 门店公开资料和营业时间 | `petlife:public:shop:v2` | 300～360秒 | 资料、营业时间、营业状态变更同事务记录失效任务，提交后删除 |
| 服务分类 | `petlife:public:categories` | 1800～1860秒 | 分类新增、修改、停用、删除后失效 |
| 服务目录与详情 | `petlife:public:services` | 300～360秒 | 服务保存、上下架、删除和分类变化后失效 |
| 公开评价分页 | `petlife:public:reviews:v{revision}:page:{page}:size:{size}` | 120～150秒 | 新评价、隐藏、恢复同事务递增数据库版本 |
| 公开评分汇总 | `petlife:public:reviews:v{revision}:summary` | 120～150秒 | 与评价分页共用版本 |

门店营业暂停状态每次仍从数据库读取覆盖缓存；下单、报价、容量、权限、优惠券和订单状态仍直接查库。经营后台不使用公开资料缓存。服务目录采用单店完整目录缓存，再筛选分页，适合当前小目录。公开详情接口新增`GET /api/v1/public/services/{id}`，复用目录内容和同一失效键，仅返回上架且分类有效的服务；不按任意ID创建大量缓存键。

公开评价仅缓存前20页，每页1～100条，其他页直接查询数据库。没有评价时空列表正常缓存；通用缓存适配器对不存在的结果支持30秒空值缓存。缓存损坏时回源重新写入。事务内部查询不读写公共缓存，避免将未提交数据发布出去。

## 内存上限与淘汰

两套 Docker 部署配置（`deploy/compose.yml`、`deploy/compose.app.yml`）均默认设置 `maxmemory=256mb`、`maxmemory-policy=allkeys-lru`，保留 AOF 持久化。达到内存上限时，Redis 从所有键中近似选择最近较少使用的键进行淘汰，缓存未命中后由业务回源 MySQL。该策略适用于当前可重建的缓存数据，不应在同一 Redis 实例存放不可丢失的业务状态。

可在 Compose 使用的环境变量文件中设置 `REDIS_MAXMEMORY=512mb` 等值调整上限；未设置时使用 256mb。此上限并非 Redis 进程总内存限制，需为进程开销、持久化缓冲与重写预留额外主机内存。修改后重新运行对应的 Compose 启动命令，使 Redis 容器按新配置重建；仅重启旧容器不会更新启动参数。独立安装的 Redis 不受这些 Compose 配置影响。

启动后可用 `redis-cli CONFIG GET maxmemory maxmemory-policy` 核实：默认应返回 `268435456` 和 `allkeys-lru`。

## 失效与一致性

门店和目录沿用Cache Aside：业务事务记录`cache_invalidation_task`，提交后尽力删除，定时任务再次删除并标记完成；失败每分钟重试，TTL兜底。缓存回填与删除仍可能竞争，公开展示可能短时陈旧，交易查询不受其影响。

评价隐藏需要更严格的失效。`V5__public_review_cache.sql`新增`public_cache_revision`，每次创建评价或改变可见性，在同一数据库事务中递增版本。公开查询先读已提交的版本，再访问对应Redis键。提交后新请求不会再使用旧版本，即使一个旧请求随后回填旧内容，也只写入旧版本键。旧键通过TTL自然回收，无需KEYS/SCAN或批量删分页键。

这个方案每次公开评价/评分查询仍有一次轻量的数据库主键查询，主要减少评价分页、关联和评分聚合查询。与更新并发、已经读取旧版本的在途请求仍可能返回旧结果；不宣称取消所有在途请求或实现数据库与Redis原子事务。昵称脱敏展示随分页TTL刷新。

## 验证和复现

新增`PublicRedisIntegrationTest`，使用真实MySQL和真实Redis，验证缓存命中不重复查询业务Mapper、TTL、资料和营业时间更新、目录与详情共享缓存、上下架/分类停用/删除失效、评价创建/隐藏/恢复和评分变化、延迟回填竞争、回滚不污染缓存、缓存损坏、空值和真实连接失败回退。已有`CacheIntegrationTest`继续验证持久化失效任务的故障恢复重试。

运行全部测试：

```powershell
# .env.test必须指向独立petlife_test数据库。
# 另行启动专用Redis：127.0.0.1:16379，测试用DB15，无密码。
# 16380必须无服务，用于连接失败测试；不要使用业务Redis测试。
./scripts/test.ps1 -Integration -Redis -EnvFile .env.test
```

测试会修改隔离测试库和专用Redis中的项目键，不执行FLUSHDB/FLUSHALL。真实Redis测试需要显式设置`-Redis`，普通测试会跳过；测试结果不可把跳过计为通过。

本机实测版本为MySQL 8.0.44和Redis **3.2.100**（现有Windows工具），不代表Redis7验证。生产/新部署建议使用`deploy/compose.yml`提供的Redis7；该Compose仍未在本环境实际启动。完整执行结果保存在被Git忽略的`.runtime/public-cache-test.log`。

本次完整后端回归：**39个测试，0失败、0错误、0跳过**，其中5个为真实Redis集成测试，3个为模拟故障与持久化失效任务测试。验证环境的Redis和MySQL临时实例在测试后关闭；运行项目时需要自行启动日常使用的服务。
