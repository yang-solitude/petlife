# 宠友生活

面向个体宠物服务商户的单店经营与预约系统。系统本身属于一家商户，包含顾客端和商家经营后台，采用模块化单体架构，目标是完成可本地运行、可验证、适合学习与面试讲解的业务闭环。

**第二、三阶段后端已实现。** 包含真实 MySQL 事务、JWT 鉴权、预约订单闭环、优惠券、公开目录缓存和经营统计。Vue 前端属于第四阶段，当前未实现。

首版流程：查看本店服务 → 选择宠物与服务 → 选择预约时段 → 下单占位 → 模拟支付 → 到店核销 → 完成服务 → 评价。没有商家入驻、平台审核、多商家目录或独立平台管理端。

技术栈：Java 17、Spring Boot 3.5.7、Maven Wrapper 3.9.14、MySQL 8、MyBatis-Plus 3.5.14、Redis、Spring Security + JWT、springdoc 2.8.14。支付使用 dev/test 本地模拟适配器，上传使用本地文件适配器。

启动入口见 [运行与验证](docs/08-running-and-verification.md)，完成范围与实际测试结果见 [交付报告](docs/09-delivery-and-test-report.md)。设计和源码参考记录见 [文档索引](docs/README.md)。

本地启动（先准备 JDK 17、MySQL 8）：

```powershell
Copy-Item .env.example .env
# 编辑数据库连接、随机密钥、OWNER_PASSWORD 和 DEMO_USER_PASSWORD
# 创建 petlife 空库；Flyway 会自动建表
./scripts/run.ps1 -Initialize -Demo
```

经营者默认 `owner`，演示顾客 `user_a` / `user_b`；密码由本地环境变量指定，没有仓库内通用演示密码。首次运行后正常启动用 `./scripts/run.ps1`。演示排班随当前日期生成。

启动后访问 [Swagger UI](http://localhost:8080/swagger-ui.html)；手工请求见 [接口示例](docs/api-examples.http)，离线契约见 [OpenAPI](docs/openapi.json)。

```powershell
./mvnw.cmd test
# 真实 MySQL 集成测试需要独立 petlife_test 库及 .env.test：
./scripts/test.ps1 -Integration -EnvFile .env.test
```

普通 test 默认跳过数据库集成测试；不要把跳过视为通过。核心容量、券库存、幂等和金额以 MySQL 约束/事务保证，Redis 不可用时公开查询回退数据库。当前仅单店、单经营者、每单一宠一服务；真实支付、前端和 Redis 7 服务端实测仍见交付报告的边界说明。真实密钥、上传和构建产物均已忽略；未执行 Git 提交或推送。
