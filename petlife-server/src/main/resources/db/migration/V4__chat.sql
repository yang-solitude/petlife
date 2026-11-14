CREATE TABLE chat_conversation (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
 shop_id TINYINT UNSIGNED NOT NULL DEFAULT 1,
 customer_id BIGINT UNSIGNED NOT NULL,
 last_message_seq BIGINT NOT NULL DEFAULT 0,
 last_content VARCHAR(2000) NOT NULL DEFAULT '',
 updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 UNIQUE(shop_id,customer_id), FOREIGN KEY(shop_id) REFERENCES shop(id),
 FOREIGN KEY(customer_id) REFERENCES account(id), CHECK(shop_id=1), CHECK(last_message_seq>=0),
 INDEX(updated_at,id)
) ENGINE=InnoDB;
CREATE TABLE chat_message (
 id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
 conversation_id BIGINT UNSIGNED NOT NULL, seq BIGINT NOT NULL,
 sender_id BIGINT UNSIGNED NOT NULL,
 client_message_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 content VARCHAR(2000) NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 FOREIGN KEY(conversation_id) REFERENCES chat_conversation(id),
 FOREIGN KEY(sender_id) REFERENCES account(id),
 UNIQUE(conversation_id,seq), UNIQUE(conversation_id,sender_id,client_message_id), CHECK(seq>0), INDEX(sender_id,created_at)
) ENGINE=InnoDB;
CREATE TABLE chat_read_cursor (
 conversation_id BIGINT UNSIGNED NOT NULL, account_id BIGINT UNSIGNED NOT NULL,
 last_read_seq BIGINT NOT NULL DEFAULT 0,
 PRIMARY KEY(conversation_id,account_id),
 FOREIGN KEY(conversation_id) REFERENCES chat_conversation(id),
 FOREIGN KEY(account_id) REFERENCES account(id), CHECK(last_read_seq>=0)
) ENGINE=InnoDB;
