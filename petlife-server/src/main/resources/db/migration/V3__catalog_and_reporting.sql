ALTER TABLE service_category ADD COLUMN deleted_at DATETIME(3), ADD INDEX idx_service_category_deleted (enabled, deleted_at, sort_order, id);
ALTER TABLE service_item ADD COLUMN deleted_at DATETIME(3), ADD INDEX idx_service_item_deleted (shop_id, status, deleted_at, category_id, id);
ALTER TABLE service_order ADD INDEX idx_user_appointment (user_id,start_at,id);
CREATE TABLE booking_day (
  date DATE PRIMARY KEY, closed BOOLEAN NOT NULL DEFAULT FALSE, reason VARCHAR(200) NOT NULL DEFAULT '',
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB;
