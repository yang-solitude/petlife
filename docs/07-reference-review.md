# 07 参考源码检查记录

检查日期：2026-10-23（Asia/Shanghai）。两个用户指定路径均存在源码；只检查下面的相关文件和片段，没有声称完整阅读或验证其全部业务、运行配置和测试。未复制私密配置、真实密钥、数据库数据或第三方支付参数，未修改参考仓库。后续按用户澄清，应用这些思路的目标是自营单店，而不是多商家平台。

## 1. animals 现状

`E:\animals` 开始时只有已初始化的 `.git`，没有 pom.xml、package.json 或应用源码。Git 显示 master 分支尚无提交。在工作区、两个参考路径及相关父目录查找，未找到适用的 AGENTS.md。项目将独立新建，不把参考项目作为 Git 子模块或直接覆盖其中任何文件。

## 2. 苍穹外卖

路径 `E:\cangqiongwaimai\sky-take-out`。

| 已读取位置（相对参考仓库） | 实际观察 | 本项目处理 |
| --- | --- | --- |
| `pom.xml`、`sky-server/pom.xml` | 根聚合 sky-common/sky-pojo/sky-server；Boot 2.7.3；MyBatis、PageHelper、JWT 等依赖 | 借鉴聚合工程和公共能力分层；重新选择 Boot 3/Jakarta/MyBatis-Plus 兼容依赖，不直接拷贝旧 pom |
| `sky-server/src/main/java/com/sky/service/impl/OrderServiceImpl.java` 的下单/付款/取消/完成相关片段 | submitOrder 使用事务，写订单与明细；包含付款、取消、履约等动作 | 借鉴订单快照、事务编排和动作式接口；新增预约连续片、宠物权限、幂等和严格状态条件 |
| `sky-server/src/main/resources/mapper/OrderMapper.xml` | 有订单/用户/状态等分页条件；通用 update 的 WHERE 为订单 ID | 本项目每个角色查询强制归属，流转 UPDATE 带预期旧状态，不复用仅按 ID 更新状态模式 |
| `sky-server/src/main/java/com/sky/task/OrderTask.java` | 每分钟查 15 分钟前待支付单并取消；有配送订单定时完成逻辑 | 借鉴超时扫描，改为逐单事务释放预约/券；宠物服务不能按时间自动完成，必须商家履约 |
| `sky-server/src/main/java/com/sky/interceptor/JwtTokenUserInterceptor.java` | MVC 拦截器解析 JWT、将用户 ID 放 BaseContext | 改用 Spring Security 请求上下文、token_version 与数据库权限；不打印原始 token |

未运行苍穹外卖，也未核实其整套支付/退款能力。以上不是对参考项目的完整安全审计；指出局部实现差异仅用于说明本项目为什么需要自己的业务约束。

## 3. 黑马点评

路径 `E:\dianping\DP\hm-dianping`。

| 已读取位置（相对参考仓库） | 实际观察 | 本项目处理 |
| --- | --- | --- |
| `pom.xml` | Boot 2.3.12.RELEASE、Java 1.8、MyBatis-Plus 3.4.3、Redisson 3.13.6 | 借鉴数据访问组织方式，重新选 Boot 3 starter，不声称能原样迁移依赖 |
| `src/main/java/com/hmdp/service/impl/ShopServiceImpl.java` | 当前 queryById 调用 queryWithPassThrough；互斥/逻辑过期调用是注释示例；更新数据库后调用删除缓存；有按类型/GEO 查询 | 首版仅本店资料和服务目录 Cache Aside；写后失效调整为提交后删除并持久化重试；不做多店检索、GEO 或多种缓存策略堆叠 |
| `src/main/java/com/hmdp/utils/CacheClient.java` 相关方法 | 空值缓存、逻辑过期、互斥重建等辅助能力；可见逻辑过期线程池和 SET NX 锁示例 | 借鉴穿透/击穿问题意识；首版先 TTL/空值缓存与数据库回退，不照搬锁示例 |
| `src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java` | Lua 资格判断、Redis Stream 消费、Redisson 用户锁、数据库条件扣库存/建单；文件中同时存在历史注释版本 | 识别高并发库存与一人限制的需求；本项目普通领券先使用唯一约束+数据库事务，不把异步返回订单号等同于预约已成功 |
| `src/main/resources/seckill.lua` | Redis 先校验库存/一人限制、扣库存、写用户集合并 XADD stream.orders | 宠物预约需多个连续片和数据库终态一致，不用单件秒杀库存脚本直接改造 |
| `src/main/java/com/hmdp/utils/RefreshTokenInterceptor.java` | 以 token 从 Redis Hash 取用户、刷新 TTL、写 UserHolder 并结束时清理 | 按用户指定采用 Security + JWT，不声称此参考实现本身就是 JWT |

未运行黑马点评或其异步消费者，未验证 Stream 消费组配置、事务代理和消息恢复行为。没有把源码包含某类示例视为它已在本机运行正确。

## 4. 最终借鉴边界

保留“清晰分层、业务快照、动作式履约、超时回收、本店资料、评价、缓存问题意识、库存条件更新”的学习价值。宠物服务独立设计共享连续容量、适用宠物、到店时间窗、爽约、全额模拟退款与券生命周期；实现从自营单店自身的规则、数据库约束和测试出发，不照搬多商家目录或平台运营模型。
