CREATE TABLE account (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, username VARCHAR(32) NOT NULL UNIQUE,
 password_hash VARCHAR(100) NOT NULL, nickname VARCHAR(40) NOT NULL, phone VARCHAR(20), avatar_asset_id BIGINT UNSIGNED,
 role VARCHAR(16) NOT NULL, owner_guard TINYINT GENERATED ALWAYS AS (IF(role='MERCHANT',1,NULL)) STORED UNIQUE,
 enabled BOOLEAN NOT NULL DEFAULT TRUE, token_version INT NOT NULL DEFAULT 0,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 CHECK(role IN ('USER','MERCHANT')), CHECK(token_version>=0)
) ENGINE=InnoDB;
CREATE TABLE shop (
 id TINYINT UNSIGNED PRIMARY KEY, owner_account_id BIGINT UNSIGNED NOT NULL UNIQUE,
 name VARCHAR(100) NOT NULL, address VARCHAR(255) NOT NULL, contact_phone VARCHAR(20) NOT NULL,
 description VARCHAR(2000) NOT NULL DEFAULT '', cover_asset_id BIGINT UNSIGNED,
 operation_status VARCHAR(16) NOT NULL DEFAULT 'PAUSED', version INT NOT NULL DEFAULT 0,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 FOREIGN KEY(owner_account_id) REFERENCES account(id), CHECK(id=1), CHECK(operation_status IN ('OPEN','PAUSED'))
) ENGINE=InnoDB;
CREATE TABLE pet_profile (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, user_id BIGINT UNSIGNED NOT NULL, nickname VARCHAR(40) NOT NULL,
 species VARCHAR(8) NOT NULL, breed VARCHAR(80), birth_date DATE, sex VARCHAR(8) NOT NULL,
 weight_kg DECIMAL(6,2) NOT NULL, notes VARCHAR(500) NOT NULL DEFAULT '', avatar_asset_id BIGINT UNSIGNED, deleted_at DATETIME(3),
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 FOREIGN KEY(user_id) REFERENCES account(id), CHECK(species IN ('CAT','DOG')), CHECK(sex IN ('UNKNOWN','MALE','FEMALE')), CHECK(weight_kg>0), INDEX(user_id,deleted_at,id)
) ENGINE=InnoDB;
CREATE TABLE shop_business_hour (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, shop_id TINYINT UNSIGNED NOT NULL DEFAULT 1, weekday TINYINT NOT NULL,
 start_time TIME NOT NULL, end_time TIME NOT NULL, UNIQUE(shop_id,weekday,start_time), FOREIGN KEY(shop_id) REFERENCES shop(id),
 CHECK(shop_id=1), CHECK(weekday BETWEEN 1 AND 7), CHECK(start_time<end_time)
) ENGINE=InnoDB;
CREATE TABLE service_category (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, name VARCHAR(50) NOT NULL UNIQUE, sort_order INT NOT NULL DEFAULT 0, enabled BOOLEAN NOT NULL DEFAULT TRUE,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB;
CREATE TABLE service_item (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, shop_id TINYINT UNSIGNED NOT NULL DEFAULT 1, category_id BIGINT UNSIGNED NOT NULL,
 name VARCHAR(100) NOT NULL, description VARCHAR(2000) NOT NULL DEFAULT '', price DECIMAL(10,2) NOT NULL,
 duration_minutes SMALLINT NOT NULL, pet_species VARCHAR(8) NOT NULL, min_weight_kg DECIMAL(6,2) NOT NULL, max_weight_kg DECIMAL(6,2) NOT NULL,
 status VARCHAR(16) NOT NULL DEFAULT 'DRAFT', version INT NOT NULL DEFAULT 0, cover_asset_id BIGINT UNSIGNED,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 FOREIGN KEY(shop_id) REFERENCES shop(id), FOREIGN KEY(category_id) REFERENCES service_category(id), CHECK(shop_id=1), CHECK(price>=0),
 CHECK(duration_minutes BETWEEN 30 AND 240 AND MOD(duration_minutes,30)=0), CHECK(min_weight_kg>0 AND max_weight_kg>=min_weight_kg),
 CHECK(pet_species IN ('CAT','DOG')), CHECK(status IN ('DRAFT','ON_SALE','OFF_SALE')), INDEX(shop_id,status,category_id,id)
) ENGINE=InnoDB;
CREATE TABLE booking_slot (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, shop_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
 start_at DATETIME(3) NOT NULL, end_at DATETIME(3) NOT NULL, capacity INT NOT NULL, reserved_count INT NOT NULL DEFAULT 0, enabled BOOLEAN NOT NULL DEFAULT TRUE,
 UNIQUE(shop_id,start_at), UNIQUE(id,shop_id), FOREIGN KEY(shop_id) REFERENCES shop(id), CHECK(shop_id=1),
 CHECK(end_at=DATE_ADD(start_at,INTERVAL 30 MINUTE)), CHECK(reserved_count>=0 AND reserved_count<=capacity), INDEX(shop_id,start_at,enabled)
) ENGINE=InnoDB;
CREATE TABLE service_order (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, order_no VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
 user_id BIGINT UNSIGNED NOT NULL, shop_id TINYINT UNSIGNED NOT NULL DEFAULT 1, pet_id BIGINT UNSIGNED NOT NULL, service_id BIGINT UNSIGNED NOT NULL,
 status VARCHAR(32) NOT NULL, payment_status VARCHAR(16) NOT NULL, capacity_state VARCHAR(16) NOT NULL,
 start_at DATETIME(3) NOT NULL, end_at DATETIME(3) NOT NULL, payment_deadline DATETIME(3) NOT NULL,
 paid_at DATETIME(3), checked_in_at DATETIME(3), completed_at DATETIME(3), cancelled_at DATETIME(3), closed_at DATETIME(3), no_show_at DATETIME(3), cancel_reason VARCHAR(500), user_remark VARCHAR(500),
 verification_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin, verification_ciphertext VARCHAR(512),
 shop_name_snapshot VARCHAR(100) NOT NULL, shop_address_snapshot VARCHAR(255) NOT NULL, shop_phone_snapshot VARCHAR(20) NOT NULL,
 pet_name_snapshot VARCHAR(40) NOT NULL, pet_species_snapshot VARCHAR(8) NOT NULL, pet_breed_snapshot VARCHAR(80), pet_birth_date_snapshot DATE, pet_weight_snapshot DECIMAL(6,2) NOT NULL, pet_notes_snapshot VARCHAR(500),
 service_name_snapshot VARCHAR(100) NOT NULL, category_name_snapshot VARCHAR(50) NOT NULL, service_version_snapshot INT NOT NULL, duration_minutes_snapshot SMALLINT NOT NULL,
 original_amount DECIMAL(10,2) NOT NULL, discount_amount DECIMAL(10,2) NOT NULL DEFAULT 0, payable_amount DECIMAL(10,2) NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 UNIQUE(id,shop_id), FOREIGN KEY(user_id) REFERENCES account(id), FOREIGN KEY(shop_id) REFERENCES shop(id), FOREIGN KEY(pet_id) REFERENCES pet_profile(id), FOREIGN KEY(service_id) REFERENCES service_item(id), CHECK(shop_id=1),
 CHECK(original_amount>=0 AND discount_amount>=0 AND discount_amount<=original_amount AND payable_amount=original_amount-discount_amount), CHECK(end_at>start_at AND payment_deadline>created_at),
 CHECK((status='PENDING_PAYMENT' AND payment_status='UNPAID' AND capacity_state='HELD') OR
 (status IN ('PENDING_SERVICE','IN_SERVICE','COMPLETED') AND payment_status='PAID' AND capacity_state='HELD') OR
 (status='CLOSED' AND payment_status='UNPAID' AND capacity_state='RELEASED') OR
 (status='CANCELLED' AND payment_status IN ('UNPAID','REFUNDED') AND capacity_state='RELEASED') OR
 (status='NO_SHOW' AND payment_status='PAID' AND capacity_state='RELEASED')),
 INDEX(user_id,created_at,id), INDEX(shop_id,status,start_at,id), INDEX(status,payment_deadline,id), INDEX(status,start_at,id), INDEX(pet_id,status,start_at,end_at)
) ENGINE=InnoDB;
CREATE TABLE order_slot (
 order_id BIGINT UNSIGNED NOT NULL, slot_id BIGINT UNSIGNED NOT NULL, shop_id TINYINT UNSIGNED NOT NULL DEFAULT 1, PRIMARY KEY(order_id,slot_id), INDEX(slot_id,order_id),
 FOREIGN KEY(order_id,shop_id) REFERENCES service_order(id,shop_id), FOREIGN KEY(slot_id,shop_id) REFERENCES booking_slot(id,shop_id), CHECK(shop_id=1)
) ENGINE=InnoDB;
CREATE TABLE order_status_log (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, order_id BIGINT UNSIGNED NOT NULL, from_status VARCHAR(32), to_status VARCHAR(32) NOT NULL,
 actor_id BIGINT UNSIGNED, actor_role VARCHAR(16) NOT NULL, reason VARCHAR(500) NOT NULL, trace_id VARCHAR(64), created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 FOREIGN KEY(order_id) REFERENCES service_order(id), FOREIGN KEY(actor_id) REFERENCES account(id), INDEX(order_id,id)
) ENGINE=InnoDB;
CREATE TABLE payment_record (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, payment_no VARCHAR(36) NOT NULL UNIQUE, order_id BIGINT UNSIGNED NOT NULL UNIQUE, user_id BIGINT UNSIGNED NOT NULL,
 channel VARCHAR(16) NOT NULL DEFAULT 'MOCK', amount DECIMAL(10,2) NOT NULL, status VARCHAR(16) NOT NULL, paid_at DATETIME(3) NOT NULL,
 FOREIGN KEY(order_id) REFERENCES service_order(id), FOREIGN KEY(user_id) REFERENCES account(id), CHECK(amount>=0), CHECK(status IN ('SUCCESS','REFUNDED')), INDEX(paid_at)
) ENGINE=InnoDB;
CREATE TABLE payment_event (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, provider VARCHAR(16) NOT NULL, provider_event_id VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 payment_id BIGINT UNSIGNED NOT NULL, payload_hash VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, processed_at DATETIME(3) NOT NULL,
 UNIQUE(provider,provider_event_id), FOREIGN KEY(payment_id) REFERENCES payment_record(id)
) ENGINE=InnoDB;
CREATE TABLE refund_record (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, refund_no VARCHAR(36) NOT NULL UNIQUE, order_id BIGINT UNSIGNED NOT NULL UNIQUE, payment_id BIGINT UNSIGNED NOT NULL UNIQUE,
 amount DECIMAL(10,2) NOT NULL, reason VARCHAR(500) NOT NULL, actor_id BIGINT UNSIGNED NOT NULL, refunded_at DATETIME(3) NOT NULL,
 FOREIGN KEY(order_id) REFERENCES service_order(id), FOREIGN KEY(payment_id) REFERENCES payment_record(id), FOREIGN KEY(actor_id) REFERENCES account(id), CHECK(amount>=0), INDEX(refunded_at)
) ENGINE=InnoDB;
CREATE TABLE idempotency_record (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, actor_id BIGINT UNSIGNED NOT NULL, operation VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL, request_hash VARCHAR(64) NOT NULL, resource_type VARCHAR(32), resource_id BIGINT UNSIGNED, result_json JSON,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), UNIQUE(actor_id,operation,request_key), FOREIGN KEY(actor_id) REFERENCES account(id)
) ENGINE=InnoDB;
CREATE TABLE review (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, order_id BIGINT UNSIGNED NOT NULL UNIQUE, user_id BIGINT UNSIGNED NOT NULL, shop_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
 rating TINYINT NOT NULL, content VARCHAR(1000) NOT NULL, visibility VARCHAR(16) NOT NULL DEFAULT 'VISIBLE', moderation_reason VARCHAR(500), moderated_by BIGINT UNSIGNED, moderated_at DATETIME(3),
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 FOREIGN KEY(order_id) REFERENCES service_order(id), FOREIGN KEY(user_id) REFERENCES account(id), FOREIGN KEY(shop_id) REFERENCES shop(id), FOREIGN KEY(moderated_by) REFERENCES account(id),
 CHECK(shop_id=1), CHECK(rating BETWEEN 1 AND 5), CHECK(visibility IN ('VISIBLE','HIDDEN')), INDEX(shop_id,visibility,created_at,id), INDEX(user_id,id)
) ENGINE=InnoDB;
CREATE TABLE audit_log (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, actor_id BIGINT UNSIGNED NOT NULL, action VARCHAR(64) NOT NULL, target_type VARCHAR(32) NOT NULL, target_id BIGINT UNSIGNED,
 reason VARCHAR(500), before_json JSON, after_json JSON, trace_id VARCHAR(64), created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), FOREIGN KEY(actor_id) REFERENCES account(id), INDEX(target_type,target_id,id)
) ENGINE=InnoDB;
CREATE TABLE file_asset (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, owner_id BIGINT UNSIGNED NOT NULL, storage_provider VARCHAR(16) NOT NULL DEFAULT 'LOCAL', storage_key VARCHAR(100) NOT NULL,
 content_type VARCHAR(40) NOT NULL, byte_size BIGINT NOT NULL, width INT NOT NULL, height INT NOT NULL, purpose VARCHAR(16) NOT NULL,
 visibility VARCHAR(16) NOT NULL DEFAULT 'PRIVATE', bound_at DATETIME(3), created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE(storage_provider,storage_key), FOREIGN KEY(owner_id) REFERENCES account(id), CHECK(visibility IN ('PRIVATE','PUBLIC')), INDEX(owner_id,id)
) ENGINE=InnoDB;
ALTER TABLE account ADD FOREIGN KEY(avatar_asset_id) REFERENCES file_asset(id);
ALTER TABLE pet_profile ADD FOREIGN KEY(avatar_asset_id) REFERENCES file_asset(id);
ALTER TABLE shop ADD FOREIGN KEY(cover_asset_id) REFERENCES file_asset(id);
ALTER TABLE service_item ADD FOREIGN KEY(cover_asset_id) REFERENCES file_asset(id);
