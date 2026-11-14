# 顾客与店长实时咨询

第一期采用单实例 Spring WebSocket + MySQL，支持文本聊天。顾客和店长登录后均从底部“咨询”进入。每位顾客与本店只有一个会话，店长可选择顾客回复。

## 启动

沿用 README 中的后端和前端启动方式；Flyway 自动执行 `V4__chat.sql`，新增会话、消息、已读游标三张表。不需要 Redis 或 RabbitMQ。开发环境 Vite 已开启 WebSocket 代理；生产反向代理也需要转发 WebSocket Upgrade。前端 `VITE_API_ROOT` 同时用于 REST 和 WebSocket 地址，Origin 必须在后端 `CORS_ALLOWED_ORIGINS` 中。

## 接口

所有 REST 接口前缀 `/api/v1/chat`，需要 JWT：

| 方法 | 路径 | 用途 |
|---|---|---|
| POST | `/ticket` | 签发30秒有效、一次性连接票据 |
| POST | `/conversations` | 顾客创建或取得本店会话 |
| GET | `/conversations?before=0` | 按会话ID倒序分页，每页50条 |
| GET | `/conversations/{id}/messages` | 最近50条，按seq升序返回 |
| GET | `/conversations/{id}/messages?before={seq}` | 查询更早消息 |
| GET | `/conversations/{id}/messages?after={seq}` | 按seq升序补拉，每次最多50条 |
| POST | `/conversations/{id}/messages` | REST发送，参数clientMessageId/content |
| PUT | `/conversations/{id}/read` | 更新已读游标，参数seq |

WebSocket：`/api/v1/chat/ws?ticket=...`。不在URL中传长期JWT。握手校验Origin和一次性票据，连接有效期不超过签发票据时的JWT有效期。每次发送和推送均重新校验账号状态和tokenVersion；心跳也会校验。代理日志应排除票据查询参数。

发送帧：

```json
{"type":"send","conversationId":"1","clientMessageId":"UUID","content":"想咨询一下护理需求"}
```

服务端返回 `ack`（数据库已提交）和 `message`（在线推送），二者都携带message对象；前端按消息ID去重。`read`事件表示对方已读到的seq，`error`提供code/message。客户端每20秒发送`ping`，服务端返回`pong`。发送确认超时或断线时保留原clientMessageId供重试。待确认消息目前只保存在页面内存，刷新页面会丢失未确认草稿，已提交消息仍可查历史。

## 一致性和并发

- `UNIQUE(shop_id,customer_id)`保证每位顾客只有一个本店会话。
- 消息事务先锁发送账号，再锁会话行，分配递增seq；保存消息并更新最近消息后提交，提交后才能确认和推送。
- `UNIQUE(conversation_id,sender_id,client_message_id)`保证重试幂等；同编号不同内容返回冲突。
- 每账号每分钟最多保存60条新消息；重复成功消息不计入新发送，长度1～2000字符。
- 已读游标只能前进，不能超出本会话已保存消息；未读数只统计对方发送、超过游标的消息。
- `ConcurrentHashMap`按账号和连接ID管理多端连接，最多每账号5个聊天窗口，移除操作不会误删其他连接。
- 推送线程池核心2、最大4线程，有界队列256；过载关闭对应连接，由客户端重连补拉。`ConcurrentWebSocketSessionDecorator`限制发送时间5秒、缓冲64KiB并串行化同一连接发送。
- 数据库是消息真相。在线推送允许失败或乱序，前端去重排序，使用独立补拉游标修复遗漏；每15秒、重连和恢复前台时同步。
- 顾客只能访问自己的会话，店长必须拥有本店，发送者身份取自连接；文本通过Vue插值渲染，不解析HTML。

## 验证

`./mvnw.cmd test`运行纯单元测试，数据库测试默认跳过。使用隔离的`petlife_test`和`PETLIFE_INTEGRATION=true`执行集成测试，沿用`./scripts/test.ps1 -Integration -EnvFile .env.test`。聊天集成测试会清空此测试库的聊天表，禁止对业务库运行。

本次完整后端验证34个测试，0失败、0错误、0跳过。其中聊天包含5个真实MySQL/HTTP/WebSocket集成测试及2个票据单元测试，覆盖并发幂等、序号、权限、分页、未读、限流、实时推送、离线补拉及Origin校验。前端`npm test`与`npm run build`通过。

浏览器回归脚本：`petlife-web/scripts/test-chat-ui.cjs`，需要Playwright和Chrome；设置`PETLIFE_UI_URL`、`PETLIFE_UI_ISOLATED=true`，必要时设置`PLAYWRIGHT_MODULE`和`CHROME_PATH`。使用已有隔离测试账号，覆盖双方登录、双向消息、已读、断网恢复、历史记录和390px无横向溢出。结果及截图位于被Git忽略的`.runtime/chat-*`。

## 范围

当前实现文本聊天，尚未加入图片、订单卡片、撤回、离线短信、多实例消息转发及RabbitMQ通知。后续RabbitMQ建议用于订单事件通知，采用本地Outbox和消费者幂等。当前票据和在线连接保存在本进程，不能直接多实例部署。生产规模、压测、慢连接压力和进程崩溃专项验证尚未完成。
