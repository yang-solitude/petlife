# 04 数据库设计

## 1. 通用约定

以下为逻辑结构与约束说明；可执行 DDL 已落地到 `petlife-server/src/main/resources/db/migration/V1__core.sql` 与 `V2__coupons_and_cache.sql`，已在真实 MySQL 8 空库迁移。字段类型、默认值和外键以迁移为准，例如核销哈希使用 ASCII VARCHAR 存储十六进制摘要。禁止修改已部署迁移，禁止 H2 替代并发一致性测试。

- 主键 `BIGINT UNSIGNED AUTO_INCREMENT`，API 以十进制字符串返回 ID，避免 TypeScript 精度问题；order_no/payment_no 为服务端 UUID 格式业务号并加唯一约束。
- 金额 `DECIMAL(10,2)`，Java BigDecimal，API 两位小数字符串；重量 `DECIMAL(6,2)` kg；时间 `DATETIME(3)`，遵循 02 的上海时区规则。
- 表默认 `created_at/updated_at`、InnoDB、utf8mb4；用户名规范化后唯一，UUID/幂等键/凭证哈希等用 ASCII 二进制比较。
- 状态 `VARCHAR(32)` + CHECK 允许值；不持久化 Java 枚举序号。关键非空、非负、时间前后、唯一性使用数据库约束，跨行/跨表业务由锁协议与事务补足。
- 核心外键 `ON DELETE RESTRICT`，不级联删除订单/付款/券/评价；账号停用、门店/服务下架替代物理删除。宠物逻辑删除保留外键，历史订单快照保持不变。
- 用户可见删除不抹去审计。快照与履约字段分开，普通修改 DTO 不能覆盖订单快照/财务状态。

## 2. 主要关系

```mermaid
erDiagram
    account ||--o{ pet_profile : owns
    account ||--o| shop : owns_single_shop
    shop ||--o{ shop_business_hour : opens
    shop ||--o{ service_item : offers
    service_category ||--o{ service_item : categorizes
    shop ||--o{ booking_slot : allocates
    account ||--o{ service_order : purchases
    pet_profile ||--o{ service_order : attends
    service_item ||--o{ service_order : snapshots
    service_order ||--|{ order_slot : holds
    booking_slot ||--o{ order_slot : includes
    service_order ||--o| payment_record : pays
    payment_record ||--o| refund_record : refunds
    service_order ||--o{ order_status_log : traces
    service_order ||--o| review : evaluates
    coupon_template ||--o{ user_coupon : issues
    account ||--o{ user_coupon : claims
    user_coupon o|--o{ service_order : historical_use
    user_coupon ||--o{ coupon_usage_log : records
```

图中的一对零/一付款、退款由唯一索引落实；同一原券可在取消退回后用于另一个订单，故历史订单 `user_coupon_id` 不能建全局唯一索引。

## 3. 身份、宠物、门店与服务

| 表 | 主要字段（省略通用字段） | 约束与索引 |
| --- | --- | --- |
| account | id, username VARCHAR(32), password_hash VARCHAR(100), nickname VARCHAR(40), phone VARCHAR(20) NULL, avatar_asset_id NULL, role VARCHAR(16), owner_guard TINYINT 生成列, enabled BOOL, token_version INT | UQ(username)，CHECK role IN(USER,MERCHANT)，token_version>=0；owner_guard=IF(role='MERCHANT',1,NULL) 并 UNIQUE，保证最多一个经营者；手机号非登录凭据不设必填唯一 |
| pet_profile | id, user_id, nickname VARCHAR(40), species VARCHAR(8), breed VARCHAR(80) NULL, birth_date DATE NULL, sex VARCHAR(8), weight_kg, notes VARCHAR(500), avatar_asset_id NULL, deleted_at NULL | FK user；IDX(user_id,deleted_at,id)；species CAT/DOG，sex UNKNOWN/MALE/FEMALE，weight>0；生日不可未来由应用校验 |
| shop | id TINYINT UNSIGNED 固定为 1, owner_account_id, name VARCHAR(100), address VARCHAR(255), contact_phone VARCHAR(20), description VARCHAR(2000), cover_asset_id NULL, operation_status, version INT | PK(id)、CHECK id=1，UQ(owner_account_id)，FK account；operation OPEN/PAUSED，version>=0；没有入驻或审核字段 |
| shop_business_hour | id, shop_id, weekday TINYINT, start_time TIME, end_time TIME | UQ(shop_id,weekday,start_time)，weekday 1..7、start<end；应用在门店锁下检查同日区间不重叠且对齐 30 分钟 |
| service_category | id, name VARCHAR(50), sort_order INT, enabled BOOL | UQ(name)；停用不可新引用，不物理删除 |
| service_item | id, shop_id, category_id, name VARCHAR(100), description VARCHAR(2000), price, duration_minutes SMALLINT, pet_species, min_weight_kg, max_weight_kg, status, version INT, cover_asset_id NULL | FK shop/category；price>=0，duration 30..240 且 %30=0，0<min<=max，pet_species CAT/DOG，status DRAFT/ON_SALE/OFF_SALE；IDX(shop_id,status,category_id,id) |

本店 id=1 使数据库最多一条门店记录，所有引用 shop_id 的列统一为 TINYINT UNSIGNED，并带 CHECK shop_id=1 和 FK shop；示意主键通用约定对该单例外键不适用。保留 shop_id 仅明确服务、容量和订单归属，不提供门店扩张能力。初始化器同事务建立唯一 MERCHANT 和门店，默认 PAUSED；上线启动检查该单例及 owner.role/enabled 正确，缺失则报配置错误，不自动创建无密码经营者。生成列唯一约束保证最多一个经营者，唯一经营者始终有效由受控初始化和不对其开放启停/删除接口保证。

删除 account_role、admin_guard、所有入驻/审核字段与关联逻辑。经营者可修改 name/address/contactPhone/description/coverAssetId/营业时间，使用 shop.version 乐观确认防止旧页面覆盖；不提供修改 owner_account_id 或删除门店的业务接口。

## 4. 容量、订单与履约

| 表 | 主要字段 | 必须的约束/索引 |
| --- | --- | --- |
| booking_slot | id, shop_id, start_at, end_at, capacity INT, reserved_count INT DEFAULT 0, enabled BOOL | UQ(shop_id,start_at)，UQ(id,shop_id)；FK shop；CHECK end=start+30分钟、0<=reserved<=capacity；IDX(shop_id,start_at,enabled) |
| service_order | id, order_no, user_id, shop_id, pet_id, service_id, user_coupon_id NULL, status, payment_status, capacity_state, start_at, end_at, payment_deadline, paid_at NULL, checked_in_at NULL, completed_at NULL, cancelled_at NULL, closed_at NULL, no_show_at NULL, cancel_reason NULL, user_remark VARCHAR(500) NULL, verification_hash BINARY(32) NULL, verification_ciphertext VARBINARY(512) NULL, snapshot/amount 字段（见下） | UQ(order_no)，UQ(id,shop_id)；FK user/shop/pet/service/coupon；IDX(user_id,created_at,id)，IDX(shop_id,status,start_at,id)，IDX(status,payment_deadline,id)，IDX(status,start_at,id)，IDX(pet_id,status,start_at,end_at) |
| order_slot | order_id, slot_id, shop_id | PK(order_id,slot_id)，IDX(slot_id,order_id)；组合 FK(order_id,shop_id)→order(id,shop_id)、(slot_id,shop_id)→slot(id,shop_id)，一致引用固定本店 |
| order_status_log | id, order_id, from_status NULL, to_status, actor_id NULL, actor_role, reason VARCHAR(500), trace_id VARCHAR(64) | FK order、actor；IDX(order_id,id)；系统 actor_id 为空且 actor_role=SYSTEM |

订单快照字段：`shop_name_snapshot / shop_address_snapshot / shop_phone_snapshot / pet_name_snapshot / pet_species_snapshot / pet_breed_snapshot / pet_birth_date_snapshot / pet_weight_snapshot / pet_notes_snapshot / service_name_snapshot / category_name_snapshot / service_version_snapshot / duration_minutes_snapshot / original_amount / discount_amount / payable_amount / coupon_name_snapshot / coupon_threshold_snapshot / coupon_face_value_snapshot / coupon_valid_to_snapshot`。券字段允许空；折扣默认 0。宠物注意事项仅订单本人和本店经营者的履约详情可见，不进入公开 DTO。

订单必须 CHECK：`original>=0 AND discount>=0 AND discount<=original AND payable=original-discount`、end>start、deadline>created_at；`capacity_state IN(HELD,RELEASED)`。合法组合约束：PENDING_PAYMENT/UNPAID/HELD；PENDING_SERVICE、IN_SERVICE、COMPLETED 为 PAID/HELD；CLOSED 为 UNPAID/RELEASED；CANCELLED 为 UNPAID 或 REFUNDED 且 RELEASED；NO_SHOW 为 PAID/RELEASED。应用额外验证付款、核销等时间字段完整性，测试核对约束与状态机一致。

订单的宠物归属、服务归店、时间片覆盖完整性不能仅凭单列外键证明，创建时在锁内校验；订单快照生成后不允许用户修改 user/shop/pet/service/start/end。数据库账号不对前端开放，也不提供通用动态字段更新接口。

## 5. 付款、幂等、评价与审计

| 表 | 主要字段 | 约束与用途 |
| --- | --- | --- |
| payment_record | id, payment_no, order_id, user_id, channel=MOCK, amount, status, paid_at | UQ(payment_no)，UQ(order_id)，FK order/user；amount>=0，status SUCCESS/REFUNDED；只落成功付款，不用记录假成功占位 |
| payment_event | id, provider, provider_event_id, payment_id, payload_hash BINARY(32), processed_at | UQ(provider,provider_event_id)，FK payment；同事件不同载荷拒绝；与付款同事务 |
| refund_record | id, refund_no, order_id, payment_id, amount, reason, actor_id, refunded_at | UQ(refund_no)，UQ(order_id)，UQ(payment_id)；FK order/payment/actor；仅全额本地成功退款 |
| idempotency_record | id, actor_id, operation VARCHAR(100), request_key VARCHAR(64), request_hash BINARY(32), resource_type VARCHAR(32), resource_id, result_json JSON | UQ(actor_id,operation,request_key)，FK actor；仅提交成功结果；result_json 不保存核销明文/token/密码，读取后按权限重新构造敏感响应 |
| review | id, order_id, user_id, shop_id, rating TINYINT, content VARCHAR(1000), visibility, moderation_reason NULL, moderated_by NULL, moderated_at NULL | UQ(order_id)，FK order/user/shop/moderator；rating 1..5，visibility VISIBLE/HIDDEN；IDX(shop_id,visibility,created_at,id)，IDX(user_id,id) |
| audit_log | id, actor_id, action VARCHAR(64), target_type, target_id, reason VARCHAR(500), before_json JSON NULL, after_json JSON NULL, trace_id | IDX(target_type,target_id,id)，FK actor；店铺配置、顾客启停、评价治理、模板发布等写审计，禁止记录密码/密钥 |
| file_asset | id, owner_id, storage_provider=LOCAL, storage_key, content_type, byte_size, width, height, visibility PRIVATE/PUBLIC, bound_at NULL | UQ(storage_provider,storage_key)，FK owner；IDX(owner_id,id)，私有/未绑定图片需所有权检查 |

商家经营统计直接查询订单/付款/退款/评价，不建可失步的总额字段；暂不维护店铺评分冗余字段。

## 6. 优惠券与缓存（第三阶段）

| 表 | 主要字段 | 约束与索引 |
| --- | --- | --- |
| coupon_template | id, name VARCHAR(100), threshold_amount, face_value, total_stock INT, issued_count INT, claim_from, claim_to, valid_from, valid_to, status DRAFT/PUBLISHED/STOPPED | 0<=issued_count<=total_stock，threshold>=0、face>0、from<to；IDX(status,claim_from,claim_to,id)；本店全部服务通用，无 scope/shop_id 字段 |
| user_coupon | id, template_id, user_id, status AVAILABLE/LOCKED/USED/EXPIRED, claimed_at, locked_order_id NULL, locked_at NULL, used_at NULL | UQ(template_id,user_id)，FK template/user/current order；IDX(user_id,status,id)；LOCKED/USED 时 current order 非空，其余为空 |
| coupon_usage_log | id, user_coupon_id, order_id, action LOCK/USE/RETURN/EXPIRE, from_status, to_status, actor_id NULL, occurred_at | FK coupon/order/actor；IDX(user_coupon_id,id)；跟随实际状态转换写入，重放不重复写 |
| cache_invalidation_task | id, cache_key VARCHAR(200), status PENDING/DONE, attempts INT, next_attempt_at, last_error VARCHAR(500) NULL, processed_at NULL | IDX(status,next_attempt_at,id)；随目录修改同事务插入，失败重试，完成后保留 7 天可清理 |

第二阶段 service_order 不含券 FK，仅保留金额快照；第三阶段新增模板/用户券表，再 ALTER 订单加券外键，最后 ALTER 用户券加 locked_order_id 外键，处理双向引用建表顺序。代码新增 nullable 券字段并与迁移同版本上线，既有订单 discount=0 保持不变。

## 7. 关键 SQL 契约（示意）

下面的 `:name` 表示绑定参数，下一阶段改成 MyBatis `#{name}`；不能通过字符串拼接参数生成 SQL。

```sql
-- 所有业务锁只在同一个短事务内；宠物行锁后进行普通重叠查询。
SELECT id FROM pet_profile WHERE id=:pet_id AND user_id=:user_id
  AND deleted_at IS NULL FOR UPDATE;
SELECT id FROM shop WHERE id=:shop_id FOR UPDATE;

-- 按 start_at 升序取得覆盖的片，并验证片数与连续性。
SELECT id, capacity, reserved_count, enabled FROM booking_slot
WHERE shop_id=:shop_id AND start_at>=:start_at AND start_at<:end_at
ORDER BY start_at FOR UPDATE;

UPDATE booking_slot SET reserved_count=reserved_count+1
WHERE id=:slot_id AND shop_id=:shop_id AND enabled=1
  AND reserved_count<capacity;
-- 每一片受影响行数必须=1；失败抛异常，全部回滚。

-- 新旧时间区间有交集：半开区间，防止同宠物重复预约。
SELECT id FROM service_order
WHERE pet_id=:pet_id AND (
  (status IN ('PENDING_PAYMENT','PENDING_SERVICE','IN_SERVICE')
    AND start_at<:new_end AND end_at>:new_start)
  OR (status='IN_SERVICE' AND end_at<=:db_now)
) LIMIT 1;

-- 状态转换仍带旧状态条件，业务时间/角色检查在订单锁内完成。
UPDATE service_order SET status='IN_SERVICE', checked_in_at=:db_now
WHERE id=:order_id AND shop_id=1
  AND status='PENDING_SERVICE';

-- 名额释放门闩，随后逐片扣减；与取消状态/退款/退券同事务。
UPDATE service_order SET capacity_state='RELEASED'
WHERE id=:order_id AND capacity_state='HELD';
UPDATE booking_slot SET reserved_count=reserved_count-1
WHERE id=:slot_id AND reserved_count>0;

-- 券模板库存和用户唯一领取约束共同保证正确。
UPDATE coupon_template SET issued_count=issued_count+1
WHERE id=:template_id AND status='PUBLISHED'
  AND claim_from<=:db_now AND claim_to>:db_now
  AND issued_count<total_stock;
-- 紧接插入 user_coupon，唯一冲突必须整笔回滚。
```

注意订单状态与 capacity_state 的 CHECK 是立即检查：真实取消实现必须在**同一条订单 UPDATE** 同时写目标状态、payment_status 和 RELEASED 并带 `capacity_state='HELD'`；以上释放示例只是解释门闩，不能单独执行成与旧状态冲突的中间行。随后逐片更新、写退款、退券，任何失败回滚。

## 8. 查询与统计口径

- 可预约时间：一次批量读取指定日期时间片，按服务长度滑动验证全片可用；避免每个候选开始时间单独查询。返回只是参考，写入仍重验。
- 本店首页始终展示唯一门店资料与 OPEN/PAUSED 提示，暂停不隐藏门店。服务筛选为本店 ON_SALE，按分类、关键词、价格范围、种类/体重过滤，默认 id 降序；评分以 VISIBLE 评价平均值计算，空评价显示暂无评分。不提供店铺搜索、距离排序或平台排名。
- 本店经营统计统一时间窗 `[from,to)`，默认上海当天：创建订单数按 created_at，支付笔数/金额按 paid_at，退款数/金额按 refunded_at，完成数按 completed_at。净收款=期间支付金额−期间退款金额，可能因退旧单为负；不把净收款称为利润。
- 预约数按 start_at 分桶并按状态列示，爽约按 no_show_at，评价数/平均分只统计 VISIBLE。所有商家聚合强制 shop_id，不接受客户端指定任意门店。
