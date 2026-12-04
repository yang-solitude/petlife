# 宠友生活 · 原运行与功能说明

Docker 本地演示：安装并启动 Docker Desktop 后，双击根目录 `start-docker.bat`，完成后访问 <http://localhost:8088>；停止用 `stop-docker.bat`，保留数据。首次自动生成独立账号密码及演示数据，不覆盖本机数据库。详见 [Docker 一键启动](docs/16-docker-one-click.md)。

已新增顾客与店长实时文字咨询：WebSocket、多端连接、消息持久化、发送幂等、已读和断线补拉。登录后从底部“咨询”进入，说明见 [聊天模块](docs/12-chat.md)。

面向个体宠物服务商户的单店经营与预约系统。系统本身属于一家商户，包含顾客端和商家经营后台，采用模块化单体架构，目标是完成可本地运行、可验证、适合学习与面试讲解的业务闭环。

**第二、三阶段后端与第四阶段前端已实现。** 包含真实 MySQL 事务、JWT 鉴权、预约订单闭环、优惠券、公开目录缓存、经营统计，以及连接真实接口的 Vue 顾客端与商家工作台。

首版流程：查看本店服务 → 选择宠物与服务 → 选择预约时段 → 下单占位 → 模拟支付 → 到店核销 → 完成服务 → 评价。没有商家入驻、平台审核、多商家目录或独立平台管理端。

技术栈：Java 17、Spring Boot 3.5.7、Maven Wrapper 3.9.14、MySQL 8、MyBatis-Plus 3.5.14、Redis、Spring Security + JWT、springdoc 2.8.14。支付使用 dev/test 本地模拟适配器，上传使用本地文件适配器。

开发环境现默认开启Redis缓存，覆盖门店资料与营业时间、分类、服务目录/详情、公开评价和评分汇总。Redis不可用时回退MySQL；配置及真实Redis验证见[缓存说明](docs/13-public-redis-cache.md)。

启动入口见 [运行与验证](docs/08-running-and-verification.md)，后端结果见 [交付报告](docs/09-delivery-and-test-report.md)，前端说明见 [前端交付说明](docs/10-frontend-delivery.md)。设计和源码参考记录见 [文档索引](docs/README.md)。

本地启动（先准备 JDK 17、MySQL 8）：

```powershell
# 默认读取 `petlife-server/src/main/resources/application-dev.yml`。
# 可以直接修改其中的数据库地址、用户名和密码；也可以用 .env 覆盖。
# 先创建 petlife 空库；Flyway 会自动建表
./scripts/run.ps1 -Initialize -Demo
```

经营者默认 `owner`，演示顾客 `user_a` / `user_b`；密码由本地环境变量指定，没有仓库内通用演示密码。首次运行后正常启动用 `./scripts/run.ps1`。演示排班随当前日期生成。

启动后访问 [Swagger UI](http://localhost:8080/swagger-ui.html)；手工请求见 [接口示例](docs/api-examples.http)，离线契约见 [OpenAPI](docs/openapi.json)。

```powershell
./mvnw.cmd test
# 真实 MySQL 集成测试需要独立 petlife_test 库及 .env.test：
./scripts/test.ps1 -Integration -EnvFile .env.test
```

普通 test 默认跳过数据库集成测试；不要把跳过视为通过。核心容量、券库存、幂等和金额以 MySQL 约束/事务保证，Redis 不可用时公开查询回退数据库。当前仅单店、单经营者、每单一宠一服务；真实支付和 Redis 7 服务端实测仍见交付报告的边界说明。真实密钥、上传和构建产物均已忽略。

第四阶段前端位于 `petlife-web`，启动后端后在另一个终端运行：

```powershell
cd petlife-web
npm install
npm run dev
```

浏览器访问 <http://localhost:5173>。前端包含顾客预约闭环、宠物档案、订单支付/取消，以及商家订单履约和统计工作台。

预约与经营完善版已补齐服务/分类软删除、店长配置、排班休息日、优惠券选择、评价、双方取消原因和日/月汇总。演示与验证入口见 [预约与门店经营闭环](docs/11-booking-and-operations.md)。
