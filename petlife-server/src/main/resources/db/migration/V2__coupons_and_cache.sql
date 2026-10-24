CREATE TABLE coupon_template (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, name VARCHAR(100) NOT NULL, threshold_amount DECIMAL(10,2) NOT NULL, face_value DECIMAL(10,2) NOT NULL,
 total_stock INT NOT NULL, issued_count INT NOT NULL DEFAULT 0, claim_from DATETIME(3) NOT NULL, claim_to DATETIME(3) NOT NULL,
 valid_from DATETIME(3) NOT NULL, valid_to DATETIME(3) NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 CHECK(issued_count>=0 AND issued_count<=total_stock), CHECK(threshold_amount>=0 AND face_value>0), CHECK(claim_from<claim_to AND valid_from<valid_to),
 CHECK(status IN ('DRAFT','PUBLISHED','STOPPED')), INDEX(status,claim_from,claim_to,id)
) ENGINE=InnoDB;
CREATE TABLE user_coupon (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, template_id BIGINT UNSIGNED NOT NULL, user_id BIGINT UNSIGNED NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'AVAILABLE',
 claimed_at DATETIME(3) NOT NULL, locked_order_id BIGINT UNSIGNED, locked_at DATETIME(3), used_at DATETIME(3), UNIQUE(template_id,user_id),
 FOREIGN KEY(template_id) REFERENCES coupon_template(id), FOREIGN KEY(user_id) REFERENCES account(id), INDEX(user_id,status,id),
 CHECK((status IN ('LOCKED','USED') AND locked_order_id IS NOT NULL) OR (status IN ('AVAILABLE','EXPIRED') AND locked_order_id IS NULL))
) ENGINE=InnoDB;
ALTER TABLE service_order ADD user_coupon_id BIGINT UNSIGNED,
 ADD coupon_name_snapshot VARCHAR(100), ADD coupon_threshold_snapshot DECIMAL(10,2), ADD coupon_face_value_snapshot DECIMAL(10,2), ADD coupon_valid_to_snapshot DATETIME(3),
 ADD FOREIGN KEY(user_coupon_id) REFERENCES user_coupon(id);
ALTER TABLE user_coupon ADD FOREIGN KEY(locked_order_id) REFERENCES service_order(id);
CREATE TABLE coupon_usage_log (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, user_coupon_id BIGINT UNSIGNED NOT NULL, order_id BIGINT UNSIGNED,
 action VARCHAR(16) NOT NULL, from_status VARCHAR(16), to_status VARCHAR(16) NOT NULL, actor_id BIGINT UNSIGNED, occurred_at DATETIME(3) NOT NULL,
 FOREIGN KEY(user_coupon_id) REFERENCES user_coupon(id), FOREIGN KEY(order_id) REFERENCES service_order(id), FOREIGN KEY(actor_id) REFERENCES account(id), INDEX(user_coupon_id,id)
) ENGINE=InnoDB;
CREATE TABLE cache_invalidation_task (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY, cache_key VARCHAR(200) NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'PENDING', attempts INT NOT NULL DEFAULT 0,
 next_attempt_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), last_error VARCHAR(500), processed_at DATETIME(3), created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 CHECK(status IN ('PENDING','DONE')), INDEX(status,next_attempt_at,id)
) ENGINE=InnoDB;
