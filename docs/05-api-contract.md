# 05 主要接口契约

## 1. 协议与公共约定

根路径 `/api/v1`；JSON + UTF-8，写请求使用 Bean Validation。第二、三阶段接口已实现，实际请求字段见运行中的 `/v3/api-docs` 或 [导出 OpenAPI](openapi.json)，手工示例见 [api-examples.http](api-examples.http)。本文保留语义说明，具体错误响应/字段以运行契约与 09 的实现说明为准。

- ID 全部十进制字符串；金额两位小数字符串；时间示例 `2026-10-24T10:00:00+08:00`，日期 `2026-10-24`，枚举使用英文状态名。
- 成功包裹 `{ "code":"OK", "message":"成功", "data":{}, "traceId":"..." }`；错误使用对应 HTTP 状态，`data` 可含字段校验信息，不含 SQL/堆栈/敏感凭据。
- 分页参数 `page=1,size=20`，size 最大 100；结果 `items,total,page,size`；稳定排序带 ID，防止相同时间记录顺序漂移。列表不返回全部无限数据。
- Bearer JWT：所有未标为匿名的接口均需登录；`/me` 要求 USER（通用 profile/auth 除外），`/merchant` 要求 MERCHANT 且校验为固定门店所有者；不提供 `/admin`。
- `[幂等]` 的写请求必须传 `Idempotency-Key: UUID`。动作接口返回动作首次成功凭据及订单当前状态。超时重试复用原键，发起新业务才换键。
- 不提供 `PUT /orders/{id}` 任意更新状态接口，不从请求体接收 user_id/shop所有者/角色/付款成功状态。

### 常用错误

| HTTP | code | 意义 |
| --- | --- | --- |
| 400 | VALIDATION_ERROR / INVALID_TIME_RANGE | 格式、字段或日期区间错误 |
| 401 | UNAUTHENTICATED / TOKEN_EXPIRED / TOKEN_REVOKED | 登录失效或被退出 |
| 403 | FORBIDDEN / ACCOUNT_DISABLED | 入口角色不符或账号停用 |
| 404 | RESOURCE_NOT_FOUND | 不存在或不属于本人/本店 |
| 409 | SLOT_UNAVAILABLE / PET_BOOKING_OVERLAP | 时间片不足或同宠物冲突 |
| 409 | ORDER_STATE_CONFLICT / PAYMENT_EXPIRED / CANCEL_WINDOW_CLOSED | 状态或时间政策不允许 |
| 409 | PRICE_CHANGED / SERVICE_CHANGED | 需刷新确认服务版本或报价 |
| 409 | IDEMPOTENCY_KEY_REUSED / REQUEST_IN_PROGRESS | 同键异参或同键首次请求尚未完成 |
| 409 | COUPON_UNAVAILABLE / COUPON_ALREADY_CLAIMED / COUPON_OUT_OF_STOCK | 券无效、重复领取或发完 |
| 409 | VERSION_CONFLICT / CAPACITY_BELOW_RESERVED | 旧版本更新或容量小于已占用 |
| 409 | SHOP_PAUSED | 本店暂停接收新预约；已有订单仍可处理 |
| 429 | RATE_LIMITED | 登录等入口超限 |
| 503 | DEPENDENCY_UNAVAILABLE / TRANSACTION_RETRY_EXHAUSTED | 数据库等不可用或事务重试耗尽；可复用幂等键重试 |

## 2. 登录与通用账号

| 方法 | 路径 | 权限/主要参数与结果 |
| --- | --- | --- |
| POST | `/auth/register` | 匿名；username/password/nickname，仅创建 USER；用户名唯一冲突 409 |
| POST | `/auth/login` | 匿名；username/password → accessToken、expiresIn、account{id,nickname,role}；禁用账号拒绝 |
| POST | `/auth/merchant/login` | 匿名；店长入口，username/password 必须对应 MERCHANT；顾客账号会返回 LOGIN_ROLE_MISMATCH |
| POST | `/auth/logout` | 本账号；token_version 递增，退出全部会话 |
| GET | `/profile` | 本账号资料和当前有效角色 |
| PATCH | `/profile` | nickname/phone/avatarAssetId 白名单；手机号不表示已验证 |
| POST | `/profile/change-password` | oldPassword/newPassword；成功撤销全部旧 token，重新登录 |
| POST | `/files/images` | 本账号，multipart file/purpose；AVATAR 两角色可用，SHOP/SERVICE 仅经营者可用，返回 assetId，不返回磁盘路径 |
| GET | `/public/files/{assetId}` | 匿名，仅 PUBLIC 且已绑定资产；未公开返回 404 |
| GET | `/files/{assetId}` | 本人私有/未绑定文件，校验所有权 |

## 3. 用户：宠物与公共目录

| 方法 | 路径 | 主要参数/结果 |
| --- | --- | --- |
| GET/POST | `/me/pets` | 列出本人未删除宠物；创建 nickname/species/breed/birthDate/sex/weightKg/notes/avatarAssetId |
| GET/PATCH/DELETE | `/me/pets/{petId}` | 本人查看/修改白名单/逻辑删除；存在未终结订单时删除返回 409 |
| GET | `/public/categories` | 匿名，返回启用分类，含 sortOrder |
| GET | `/public/shop` | 匿名；唯一门店资料、地址、营业时间、OPEN/PAUSED 提示、可见评价评分；暂停仍可查看 |
| GET | `/public/services` | 匿名；categoryId/keyword/minPrice/maxPrice/species/weightKg/page/size 筛选本店上架服务，返回价格/时长/version |
| GET | `/public/reviews` | 匿名分页，只有 VISIBLE，用户名脱敏，不返回手机号/宠物隐私 |
| GET | `/me/booking/availability` | serviceId/petId/date；校验本人宠物适用性，固定本店，返回可约 starts/ends/minRemaining、服务版本、serverTime；不占位；暂停返回空候选和暂停原因 |
| POST | `/me/order-quotes` | petId/serviceId/startAt/userCouponId?；固定本店，结果包含结束时间、原价/优惠/实付、serviceVersion、支付期限规则/取消截止时间；不建单不锁券 |

`minRemaining` 为该候选服务覆盖片中的最小剩余容量，仅作展示提示，不承诺下单成功。顾客端没有门店选择或 shopId 参数；传入不属于固定门店的资源视为 404。暂停期间报价/新下单返回 409 SHOP_PAUSED，历史与履约接口仍可使用。

## 4. 用户：订单、支付、评价

| 方法 | 路径 | 行为与主要输入/输出 |
| --- | --- | --- |
| POST | `/me/orders` | [幂等] petId/serviceId/startAt/userCouponId?、expectedServiceVersion、expectedOriginalAmount、expectedDiscountAmount、expectedPayableAmount、remark?；服务器重算并比对后占位下单 |
| GET | `/me/order-requests/{key}` | 按本人 CREATE_ORDER 幂等键查询已提交订单；未查到返回404，重试仍须使用原键 |
| GET | `/me/orders` | status/dateFrom/dateTo/keyword/page/size；按预约时间排序，仅本人，摘要与 allowedActions |
| GET | `/me/statistics/overview` | from/to，带 +08:00，左闭右开，最多90天；本人预约、完成、取消、收款、退款及净收款 |
| GET | `/me/orders/{orderId}` | 本人快照、状态、财务状态、时间线、付款/退款摘要、serverTime、可用动作；待服务时返回本人核销凭证 |
| POST | `/me/orders/{orderId}/mock-payment` | [幂等] 无金额输入；仅本人 dev/test；返回 paymentNo/paidAt/amount/currentOrderStatus |
| POST | `/me/orders/{orderId}/cancel` | [幂等] reason（1～500 字）；按支付前后和时间规则处理；返回状态、退款号/金额、是否释放/退券结果 |
| POST | `/me/orders/{orderId}/review` | [幂等] rating 1..5、content 1～1000 字；仅本人已完成订单且一次；返回 reviewId |
| GET | `/me/reviews` | 本人评价分页，包含是否被隐藏及治理原因 |

报价不是永久令牌，客户端确认金额只用来发现变化；计算依据仍是受锁数据库服务和券。任何版本/价格/券不一致返回 409，回滚占位，前端重新展示确认，不静默多扣钱。报价接口返回的取消规则要在支付确认页面再次显示。

创建示例（此处数据只是格式示意，日期应选当前可预约窗口）：

```json
{
  "petId": "1001",
  "serviceId": "2001",
  "startAt": "2026-10-24T10:00:00+08:00",
  "expectedServiceVersion": 3,
  "expectedOriginalAmount": "120.00",
  "expectedDiscountAmount": "0.00",
  "expectedPayableAmount": "120.00",
  "remark": "怕吹风，请留意"
}
```

创建成功 `data` 示例：

```json
{
  "orderId": "3001",
  "orderNo": "服务端生成的唯一业务号",
  "status": "PENDING_PAYMENT",
  "paymentStatus": "UNPAID",
  "startAt": "2026-10-24T10:00:00+08:00",
  "endAt": "2026-10-24T11:00:00+08:00",
  "originalAmount": "120.00",
  "discountAmount": "0.00",
  "payableAmount": "120.00",
  "paymentDeadline": "2026-10-23T18:15:00+08:00",
  "serverTime": "2026-10-23T18:00:00+08:00"
}
```

GET 接口不隐式释放名额或改变订单状态；若任务尚未处理过期订单，返回持久化状态并附 `expired=true`、正确的可用动作。支付/取消/核销等写入口先在锁内按时间结算超时/爽约，再决定动作是否适用。

## 5. 商家经营后台

经营者和唯一门店在部署时受控初始化；下列接口全部需要 MERCHANT 且与本店 owner_account_id 一致。没有商家申请、审核或创建门店接口。

| 方法 | 路径 | 行为 |
| --- | --- | --- |
| GET/PATCH | `/merchant/shop` | 本店详情；name/address/contactPhone/description/coverAssetId + expectedVersion；不得修改所有者，成功递增门店版本 |
| PUT | `/merchant/shop/operation-status` | OPEN/PAUSED + expectedVersion，成功递增门店版本；暂停只禁止新预约 |
| GET/PUT | `/merchant/shop/business-hours` | 星期区间数组 + expectedVersion；在门店锁下整体校验，不得影响已有预约，成功递增门店版本 |
| GET/POST | `/merchant/services` | 本店分页/创建草稿；categoryId/name/price/durationMinutes/petSpecies/minWeightKg/maxWeightKg 等 |
| GET/PUT | `/merchant/services/{serviceId}` | 仅本店，expectedVersion；修改递增 version，历史订单不变 |
| DELETE | `/merchant/services/{serviceId}` | expectedVersion 查询参数；软删除并下架，保留历史快照与已预约履约能力 |
| PUT | `/merchant/services/{serviceId}/status` | ON_SALE/OFF_SALE，expectedVersion；发布必须已有有效分类和完整适用信息 |
| GET | `/merchant/booking-slots` | date；本店全部片的 capacity/reservedCount/enabled |
| PUT | `/merchant/booking-slots` | date + items[{startTime,capacity,enabled}]；每次最多 48 片，全部成功或回滚；保留所有既有占位 |
| GET/PUT | `/merchant/booking-day` | 查询 date；写入 date/closed/reason；指定日期休息不得破坏已有预约 |
| GET | `/merchant/orders` | status/dateFrom/dateTo/keyword/page/size，按预约时间排序，摘要含 allowedActions；强制本店 |
| GET | `/merchant/orders/{orderId}` | 本店订单快照与状态日志，不返回本人用户核销明文 |
| POST | `/merchant/orders/{orderId}/check-in` | [幂等] verificationCode；本店、合法时间窗、待服务；返回首次 checkedInAt 与当前状态 |
| POST | `/merchant/orders/{orderId}/complete` | [幂等] 本店服务中 → 已完成；返回 completedAt |
| POST | `/merchant/orders/{orderId}/cancel` | [幂等] reason 必填，经营异常、核销前；全额模拟退款 |
| POST | `/merchant/orders/{orderId}/no-show` | [幂等] 本店待服务且超过宽限，和系统任务同规则 |
| GET | `/merchant/statistics/overview` | 第三阶段；from/to，默认当天，最多 90 天；仅本店统计 |

名额创建不能自动覆盖清零 reservedCount，请求也不接受此字段。商家“可约名额”必须由 capacity 与当前 reservedCount 推导。批量操作按 startTime 排序锁片；跨日期修改拆成日级请求，减少锁时长。

## 6. 本店基础管理（与经营使用同一后台）

| 方法 | 路径 | 行为 |
| --- | --- | --- |
| GET | `/merchant/customers` | username/enabled/page/size，仅 USER，脱敏资料，不暴露宠物完整档案 |
| PUT | `/merchant/customers/{accountId}/enabled` | enabled/reason；仅 USER，停用时递增 token_version；不能停用经营者或变更角色 |
| GET/POST | `/merchant/categories` | 全状态分类列表/新建 |
| PUT | `/merchant/categories/{categoryId}` | name/sortOrder/enabled，已有引用不物理删除 |
| DELETE | `/merchant/categories/{categoryId}` | 软删除；存在未删除服务时拒绝，需先迁移或删除服务 |
| GET | `/merchant/reviews` | visibility/page/size，仅本店 |
| PUT | `/merchant/reviews/{reviewId}/visibility` | VISIBLE/HIDDEN + reason；只改治理属性，记录审计；顾客可在本人评价页看到隐藏及原因 |

订单查询、经营异常取消、统计沿用第 5 节接口，不再重复设置平台版本。启停不等于删除。暂停本店的已有预约需继续履约或逐单取消；顾客账号停用后经营者仍可处理其未履约订单，绝不自动把订单标成已完成。评价治理只改变展示属性，原文和评分必须保留，经营者也不能代顾客评价或改分。

## 7. 优惠券（第三阶段）

| 方法 | 路径 | 行为 |
| --- | --- | --- |
| GET | `/public/coupon-templates` | 分页；仅本店可领取模板，显示门槛/面额/窗口/库存提示；不保证领取成功 |
| POST | `/me/coupon-templates/{templateId}/claim` | [幂等] 每人一张，事务库存与唯一约束；返回 userCouponId |
| GET | `/me/coupons` | status；本人券及有效期；EXPIRED 展示按当前时间计算 |
| GET | `/merchant/coupon-templates` | 本店全状态分页 |
| POST | `/merchant/coupon-templates` | 创建本店通用券草稿，threshold/faceValue/stock/领取与使用窗口，无 scope/shopId |
| PUT | `/merchant/coupon-templates/{templateId}` | 仅 DRAFT 可改规则 |
| POST | `/merchant/coupon-templates/{templateId}/publish` | 验证规则并发布，写审计 |
| POST | `/merchant/coupon-templates/{templateId}/stop` | 停止新领取，已领券仍可使用 |

第三阶段已接入 userCouponId；报价与下单真实校验并计算优惠，下单锁券、付款用券、正常取消退回原券。无券时 discountAmount 为 0.00。支付接口实际返回字段为 status、paymentNo、verificationCode 等，取消返回状态与实际退款信息；完整字段参考运行响应。并发幂等键等待与死锁重试耗尽返回 503 TRANSACTION_RETRY_EXHAUSTED，当前不返回 REQUEST_IN_PROGRESS。
