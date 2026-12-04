# CI、容器部署与聊天查询优化（2026-11-28）

## 本次完成的源码修改

### 聊天连接查询

`ChatConnections` 从每连接一个投递任务，改为同一账号、同一事件一个有界异步任务。任务开始时读取一次账号状态，每个连接仍检查角色、tokenVersion、登录过期时间。下一事件重新查库，不使用跨事件 TTL 缓存。单连接发送失败不阻断其他连接，数据库异常及任务队列拒绝时关闭对应连接，依赖已有补拉恢复。

这是每次事件的授权快照，不是数据库和网络发送间的原子授权；正在执行的投递仍可能与撤销并发，不能声称撤销可取消所有在途消息。批量串行发送最多五个连接，慢连接会影响同批其他连接的延迟，仍使用原有发送超时/缓冲限制；尚未完成慢连接压力验证。

新增五个单元测试验证：五连接一次查询、下一事件禁用生效、逐连接版本/角色/过期检查、数据库异常关闭、单连接故障隔离、单连接回复与账号不存在处理。

### CI

`.github/workflows/ci.yml` 包含三个任务：

- Java 17 + MySQL 8.0.44 + Redis 7.4.6，使用独立 `petlife_test` 执行 `verify`，发现跳过测试则失败，保留测试报告。
- Node 22 执行锁文件安装、前端测试与生产构建。
- 构建前后端镜像、Nginx 配置检查、全栈 Compose 启动及首页/门店 HTTP 冒烟。

CI 内的密码仅用于临时测试服务，不是生产凭据。尚未提交或推送，因此尚无 GitHub Actions 运行记录，不能称 CI 已通过。

### 容器化

- 新增前后端多阶段 Dockerfile，后端以非 root 用户运行，上传目录持久化。
- 新增 `deploy/compose.app.yml`，独立项目名与数据卷；MySQL/Redis 不映射宿主端口，后端不对外开放，默认前端仅绑定本机 `127.0.0.1:8088`。
- 数据库、Redis、后端健康检查；限制 Java 容器内存与日志体积。
- Nginx 支持 Vue 路由、API 及 WebSocket；WebSocket 票据不记录访问日志；不代理公网 Actuator。
- 原依赖专用 `deploy/compose.yml` 保留，但 MySQL/Redis 映射收紧到本机地址。
- `.dockerignore` 排除本地配置、密钥环境文件、上传、依赖及构建目录。

## 全栈配置使用方式（等待有 Docker 的环境验证）

1. 将 `deploy/.env.example` 复制为 `deploy/.env`，填写独立强密码、JWT 密钥及 AES-256 密钥（32 随机字节的 Base64）。保持文件私有。
2. 新空数据库第一次启动，设置 `PETLIFE_INITIALIZE=true` 和强 `OWNER_PASSWORD`。默认生产配置禁止演示数据，不会自动生成演示顾客/服务。
3. 从仓库根目录运行：

```sh
docker compose --env-file deploy/.env -f deploy/compose.app.yml config --quiet
docker compose --env-file deploy/.env -f deploy/compose.app.yml up -d --build --wait --wait-timeout 300
```

4. 默认浏览器访问 `http://localhost:8088`。若使用 `127.0.0.1` 访问，CORS_ALLOWED_ORIGINS 同步设为 `http://127.0.0.1:8088`。首次初始化后，将 `PETLIFE_INITIALIZE=false` 并清空 OWNER_PASSWORD，再执行同一条 up 命令重建配置。清空不会删除已有经营者或修改其密码。
5. 服务器推荐通过 SSH 隧道或受控 HTTPS 反向代理连接默认本机入口，不要为测试直接开放数据库端口。此配置只提供 HTTP，域名/HTTPS 尚未配置。
6. 停止使用 `docker compose --env-file deploy/.env -f deploy/compose.app.yml down`；不要加 `-v`，否则删除数据卷。已有宿主数据库/上传不会自动导入这些新卷，禁止不备份就迁移。

数据库密码在数据库首次初始化时生效。已有数据卷上仅修改 .env 不等于修改数据库账号密码；密钥也不能随意更换，否则可能使已有登录失效或核销密文无法解密。迁移前应备份数据库、上传和解密密钥，保留旧镜像；备份恢复及版本回滚仍待演练。

## 本机验证结果

- Java 17 执行 `./mvnw.cmd -B test`：53 项发现，17 项通过，0 失败、0 错误，36 项 MySQL/Redis 集成测试明确跳过。
- 包括此前 N+1 回归与本次聊天五项测试；Mapper 动态 SQL 检查通过。
- `npm.cmd test`：两个现有脚本通过。
- `npm.cmd run build`：通过；仍有前端大于 500kB 的产物告警，未在本次做拆包优化。
- 本机未发现 Docker，未运行镜像构建、Compose 配置解析/启动或真实容器 HTTP 冒烟。CI 文件和部署文件属于待实际验证，不能视为已上线。
- `git diff --check` 通过（Git 仅提示换行转换）。

## 暂未修改与未完成

- 订单关键词搜索保留 `%keyword%`，不改业务搜索语义；尚无真实数据执行计划、索引对比或延迟证据，不引入 ES、不盲目加索引。已有用户/状态/日期过滤不等于关键词能使用 B-tree 范围索引。
- JWT 解码和业务 Access 复核不删减，保留撤销与事务内校验。
- 无真实 MySQL/Redis 全量回归、HTTP 压测、P95/QPS 前后对照、WebSocket 慢连接压力验证。
- 无云服务器部署、域名、HTTPS、备份恢复演练。
- 不增加 MQ/分布式锁/微服务，不修改 README/简历、不重写 Git 历史、不提交或推送。
