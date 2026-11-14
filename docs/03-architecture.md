# 03 架构与技术决策

## 1. 模块化单体

一个 Spring Boot 进程、一个 MySQL 数据库、一家固定门店、一套事务边界。按业务组织 Java 包，模块之间通过应用接口传递命令/查询结果，不允许跨模块 Controller 互调或直接调用其他模块 Mapper。为容量、订单、券的一致性，订单应用服务可以在同一数据源事务中调用预约/优惠券模块的受限命令接口。单店记录固定 id=1；shop_id 仍作为服务、时段、订单的数据完整性外键，不代表租户隔离或可切换门店。

实际工程布局（后端模块化单体，petlife-web 为第四阶段 Vue 单应用）：

```text
animals/
  pom.xml                    Maven 聚合根，统一 Java 和依赖版本
  petlife-common/            错误码、响应、分页、时间/金额约定；不放业务 Service
  petlife-server/            唯一可执行 Spring Boot 应用
    src/main/java/com/petlife/
      bootstrap/             启动与安全、MyBatis、OpenAPI 配置
      identity/              账号、登录、角色、资料、账号状态
      pet/                   宠物档案和适用信息
      shop/                  本店资料、营业时间、预约开关
      catalog/               服务分类、服务项目、版本与上下架
      booking/               日期容量、可约开始时间、占位/释放
      order/                 订单、快照、流转、核销、超时
      payment/               模拟付款/退款、事件去重、适配接口
      review/                订单评价、可见性与治理
      coupon/                模板、领取、锁券、用券、退券
      statistics/            本店经营聚合查询
      infrastructure/        本地存储、缓存适配、持久化任务
    src/main/resources/db/migration/   Flyway SQL
  petlife-web/               Vue 3 单应用，顾客端和经营后台路由/布局
  docs/                     本阶段方案；后续增加运行与接口验证示例
  deploy/                   后续 Docker Compose 与配置模板
```

当前业务模块采用 Controller / Service 接口 / ServiceImpl / Mapper / XML 分层。Controller 负责请求校验、读取当前身份和封装响应；Service 接口定义业务能力；ServiceImpl 负责业务编排、授权、事务和幂等；Mapper 与 XML 负责绑定参数的查询、锁和增删改。账号使用 MyBatis-Plus 的 AccountMapper，其他业务查询使用 MyBatis Mapper/XML。订单编排调用 BookingService、CouponService 和 PaymentGateway，共用数据库事务。

| 模块 | 主要输入/输出与边界 |
| --- | --- |
| identity | AuthPrincipal、单一角色和有效状态；对外注册只能产生 USER，初始化经营者为 MERCHANT |
| pet | 按本人查宠物；预约取得受锁的宠物信息；商家仅见订单快照 |
| shop/catalog | 本店资料、分类/服务与受控经营；下单读取一致的营业、服务版本和适用规则 |
| booking | 给定 shop/pet/service/start 计算连续片；同事务占位/释放；不自行收款 |
| order | 创建、取消、核销、完成、超时；拥有订单聚合与快照 |
| payment | 本地成功事件与付款/退款凭据；经订单应用接口更新状态，避免循环 Bean 依赖 |
| review | 验证本人已完成订单，唯一评价；隐藏不篡改原文 |
| coupon | 同事务领券/锁券/核销/退回；第三阶段才接入订单 |
| statistics | 本店只读聚合，不通过报表修改订单 |

支付 HTTP 入口调用订单支付编排服务，后者使用 payment 的本地 Gateway/Repository 和 coupon 接口；Gateway 不反向注入订单服务。完成和评价等跨模块行为通过只读订单授权视图验证，不复制状态常量。

## 2. 技术基线

| 技术 | 方案 |
| --- | --- |
| Java / Maven | Java 17 LTS、Maven Wrapper 3.9.14 |
| Spring | Spring Boot 3.5.7、其管理的 Spring Security 6；已实际编译与启动 |
| 持久层 | MyBatis-Plus Boot 3 starter 3.5.14；Connector/J 由 Boot BOM 管理；复杂锁 SQL 使用参数绑定 JDBC，分页为显式 LIMIT/OFFSET |
| 数据库 | MySQL 8.0.16+、InnoDB、utf8mb4，依赖有效 CHECK 支持；Flyway 含对应 MySQL 支持模块，升级用版本迁移，不启动自动重建库 |
| Redis | Redis 7.x、Spring Data Redis/Lettuce；先定义可禁用的缓存适配，第三阶段接入 |
| JWT | Spring Security Resource Server + Nimbus 编解码验证；JWT 密钥取环境变量，不自写不验签的解析器 |
| 接口文档 | springdoc-openapi 2.8.14；dev 展示 Swagger UI，docs/openapi.json 为运行时导出 |
| 前端 | Vue 3 + TypeScript + Vite + Element Plus + Vue Router + Pinia；锁定 package lock |
| 测试 | JUnit 5、Spring Boot Test、MockMvc；连接隔离的真实 MySQL 8，缓存测试注入 Redis 命中/故障，未验证真实 Redis 7 |

不复制参考工程 Boot 2、`javax.servlet.*`、旧版 JWT/Swagger starter；Boot 3 使用 `jakarta.*`。JDK 的 javax.imageio 属于 Java SE 图像 API，继续使用。依赖固定在根 pom.xml。

## 3. 身份、安全与数据权限

账号以规范化用户名 + 密码注册登录；用户名 4～32 位小写 ASCII 字母/数字/下划线，密码 8～64 字符，BCrypt 编码且校验 UTF-8 不超过 72 字节。手机号仅资料字段，不假装实现短信验证。仅顾客可公开注册；经营者由显式初始化命令创建并绑定 shop.id=1，没有商家申请、ADMIN 角色或授予角色的 HTTP 接口。初始化器必须幂等，发现已有所有者时拒绝替换，不接受公开请求设置角色。

JWT 访问令牌有效期 2 小时，包含 `sub / role / tokenVersion / jti / iat / exp / iss / aud`，HS256 密钥不少于 32 字节，环境变量必填；固定算法、签发者和受众校验。首版不实现 refresh token；令牌到期重新登录。密码和账号状态变更、退出登录递增数据库 token_version，使旧 token 在下次受保护请求立即失效（退出会退出该账号所有会话，前端明确提示）。

每次受保护请求校验数据库账号 enabled/token_version 和当前角色，避免账号被停用仍持旧 JWT 操作；不把可伪造或过期的 token 内门店 ID 当作授权依据。写事务内再校验/共享锁账号，账号停用事务与在途写操作串行化。SecurityContext 请求结束由框架清理，不手写无清理的 ThreadLocal。密码、token、核销码、手机号完整值不记录日志。

经营者可切换本店 OPEN/PAUSED，暂停不隐藏本店资料或影响已有订单的处理。后台顾客启停只允许目标 role=USER，不允许停用经营者、创建第二位经营者或变更角色；首版无员工权限管理。经营者遗失凭据由受控离线重置流程恢复并撤销旧令牌，不增加公开提权或重置经营者密码的入口。

接口前缀 `/api/v1/public`、`/auth`、`/profile`、`/me`、`/merchant`。HTTP 路由鉴权 + 方法权限 + 数据归属三层：商家入口校验 MERCHANT 和固定门店所有者，查询带固定 shop_id，用户 Mapper 带 user_id。分类、顾客管理、评价管理和优惠券均归 `/merchant`，没有 `/admin`。公共 DTO 不暴露用户联系方式或内部密钥。停用分类禁止新建/修改服务引用，但不影响历史订单。

JWT 放 Authorization Bearer，前端内存保存，不用 cookie 自动携带；首版禁用 CSRF 的前提是无 cookie 身份认证。CORS 仅允许配置的本地前端 Origin，生产不使用通配。登录失败使用统一消息；首版单实例登录限速 10 次/分钟/来源 IP 并记录审计，代理来源仅信任明确配置的代理。多实例统一限流列入后续，不能把进程限流当分布式保障。

## 4. Redis：按需缓存与失败路径

缓存覆盖本店公开基础资料、营业时间、服务分类和服务目录/详情，以及公开评价和评分汇总，不缓存订单、宠物、权限、余额、剩余名额或支付真相。dev现默认开启，可设置CACHE_ENABLED=false关闭。当前实现和真实Redis验证见[13](13-public-redis-cache.md)。

| 场景 | 策略 | 失败处理 |
| --- | --- | --- |
| 公共店铺/服务详情 | Cache Aside，TTL 5 分钟 + 0～60 秒抖动；只缓存公共 DTO | Redis 读失败走 MySQL，写失败记录指标 |
| 分类 | TTL 30 分钟 + 抖动，后台修改提交后删除 | DB 提交成功即业务成功；删除失败进入持久化重试 |
| 不存在的公开 ID | 服务详情复用目录，不为任意ID创建键；通用适配器支持30秒空值缓存 | 限制正整数ID与分页大小，无权限结果不做公共缓存 |
| 公开评价与评分 | 前20页及评分汇总，TTL120～150秒，数据库版本组成缓存键 | 新评价/隐藏/恢复同事务递增版本，Redis失败回源 |
| 写后失效 | 同数据库事务写 `cache_invalidation_task`，提交后尽力删除；每分钟重试删除 | Redis 宕机不回滚已提交业务；恢复后删 key，TTL 兜底 |

缓存回填与删除可能竞争，首版承认最长约6分钟的门店/目录资料陈旧；关键交易必须直接查库并校验版本/状态。本店首页的operationStatus直接读取数据库并覆盖缓存中的展示值。公开评价和评分采用已提交的数据库版本组成缓存键，新增、隐藏和恢复同事务切换版本，旧回填不污染新版本。服务目录缓存即使仍显示已下架服务，下单校验也必须拒绝。

首版无明确热点规模，不引入缓存重建分布式锁、Redisson 或 Redis Stream；容量、券库存、幂等均由数据库承担。若后续实测出现热点，再以有界等待、租约令牌、安全释放和数据库兜底设计锁，不能用锁替代唯一约束和事务。

## 5. 文件与模拟支付适配

`FileStorage` 提供 `store/read/delete`，默认 `LocalFileStorage`；文件落点由 `STORAGE_ROOT` 指定，生成随机文件名，不直接使用用户路径。首版上传头像、店铺/服务图片：JPEG/PNG/WebP、实际解码验证、每张最大 5 MB、最大 4096×4096，拒绝 SVG/可执行内容和路径穿越。`file_asset` 记录所有者/类型/尺寸；绑定资料时校验上传者与资源权限，公开仅对已绑定展示用途的图片开放，未绑定文件仅所有者可读。数据库回滚后的孤儿文件由任务清理，文件和数据库不宣称分布式原子性。

`PaymentGateway` 提供付款与全额退款能力，本地模拟实现仅在 dev/test 启用。上传适配可独立替换为对象存储；真实支付替换必须同时升级状态机与补偿方案，见订单规则。

## 6. 运行、日志与配置计划

Compose 已提供 MySQL 8 和 Redis 7 配置及持久化命名卷；开发者可用本机服务替代。后端默认 8080，CORS 默认允许前端 5173；命令与验证示例见 08。Compose 配置已提供，本次环境未安装 Docker，未实际启动 Compose。

环境变量至少包括 `DB_URL / DB_USERNAME / DB_PASSWORD / JWT_SECRET / VERIFICATION_ENCRYPTION_KEY / REDIS_HOST / REDIS_PORT / REDIS_PASSWORD / CACHE_ENABLED / PAYMENT_MODE / STORAGE_ROOT / CORS_ALLOWED_ORIGINS / OWNER_USERNAME / OWNER_PASSWORD / DEMO_*_PASSWORD`。OWNER_* 仅在显式初始化命令使用，日常运行不读取它来重置所有者。提供 `.env.example` 和 application 配置示例，真实 `.env`、上传目录、构建产物加入 `.gitignore`，示例无真实凭据。

统一返回带 traceId 的错误，日志记录 actor/action/orderId/前后状态/耗时，不打印敏感请求体；订单状态日志和经营操作审计持久化。健康检查仅公开最小存活信息，数据库/环境细节和 OpenAPI 管理入口在生产受保护。统计/缓存/超时任务输出失败计数，避免任务异常被静默吞掉。
