CREATE TABLE IF NOT EXISTS store (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT 'Store ID',
    merchant_id BIGINT NOT NULL COMMENT 'Merchant/User ID',
    name VARCHAR(100) NOT NULL COMMENT 'Store name',
    address VARCHAR(255) COMMENT 'Store address',
    phone VARCHAR(20) COMMENT 'Store phone',
    status TINYINT DEFAULT 1 COMMENT '1=open, 0=closed',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) COMMENT='Store table';

CREATE TABLE IF NOT EXISTS store_table (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT 'Dining table ID',
    store_id BIGINT NOT NULL COMMENT 'Store ID',
    table_number VARCHAR(50) NOT NULL COMMENT 'Table number',
    qr_code_url VARCHAR(500) COMMENT 'Table QR code URL',
    current_session_id VARCHAR(50) DEFAULT NULL COMMENT 'Current dining session ID',
    status TINYINT DEFAULT 0 COMMENT '0=idle, 1=dining, 2=needs cleaning',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_store_table_number (store_id, table_number),
    INDEX idx_store_status (store_id, status)
) COMMENT='Store dining table';

CREATE TABLE IF NOT EXISTS dining_session (
    id VARCHAR(50) PRIMARY KEY COMMENT 'Dining session ID',
    store_id BIGINT NOT NULL COMMENT 'Store ID',
    table_id BIGINT NOT NULL COMMENT 'Table ID',
    party_size INT NOT NULL DEFAULT 1 COMMENT 'Party size / 就餐人数 (1-10人)',
    status VARCHAR(20) DEFAULT 'ACTIVE' COMMENT 'ACTIVE/PAID/COMPLETED',
    accumulated_tags_json TEXT COMMENT 'Accumulated session tags',
    is_recommendation_ready TINYINT DEFAULT 0 COMMENT '0=no, 1=yes',
    recommendation_record_id BIGINT COMMENT 'Generated recommendation record ID',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_store_table_status (store_id, table_id, status),
    INDEX idx_recommendation_record (recommendation_record_id)
) COMMENT='Dining session';

CREATE TABLE IF NOT EXISTS dining_session_member (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    session_id VARCHAR(50) NOT NULL COMMENT 'Dining session ID',
    openid VARCHAR(100) NOT NULL COMMENT 'Customer WeChat OpenID',
    phone VARCHAR(255) COMMENT 'Encrypted phone (enc:v1 AES-GCM)',
    nick_name VARCHAR(100) COMMENT 'WeChat nickname',
    avatar_url VARCHAR(500) COMMENT 'WeChat avatar URL',
    role VARCHAR(20) DEFAULT 'MEMBER' COMMENT 'CREATOR/MEMBER',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_session_member (session_id, openid),
    INDEX idx_openid (openid)
) COMMENT='Dining session member';

CREATE TABLE IF NOT EXISTS customer_global_profile (
    openid VARCHAR(100) PRIMARY KEY COMMENT 'WeChat OpenID',
    unionid VARCHAR(100) COMMENT 'WeChat UnionID',
    phone VARCHAR(255) COMMENT 'Encrypted phone (enc:v1 AES-GCM)',
    real_name VARCHAR(255) COMMENT 'Encrypted real name (enc:v1 AES-GCM)',
    avoid_ingredients VARCHAR(500) COMMENT 'Global avoided ingredients',
    allergens VARCHAR(500) COMMENT 'Global allergens',
    diseases VARCHAR(500) COMMENT 'Global disease restrictions',
    diet_lifestyles VARCHAR(500) COMMENT 'Global diet lifestyles',
    accumulated_tastes_json TEXT COMMENT 'Long-term taste preference summary',
    privacy_accepted TINYINT DEFAULT 0 COMMENT '0=no, 1=yes',
    consent_version VARCHAR(50) COMMENT 'Consent version',
    consent_time DATETIME COMMENT 'Consent time',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_unionid (unionid),
    INDEX idx_phone (phone)
) COMMENT='Customer global profile';

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'dish' AND COLUMN_NAME = 'gross_margin') = 0,
    'ALTER TABLE dish ADD COLUMN gross_margin DECIMAL(5,2) DEFAULT 0.60 COMMENT ''Gross margin''',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

UPDATE dish SET gross_margin = 0.60 WHERE gross_margin IS NULL;
UPDATE dish SET gross_margin = 0.58 WHERE gross_margin = 0.60;
UPDATE dish SET gross_margin = 0.85
WHERE price <= 22 AND protein <= 4 AND fat <= 8 AND calories <= 300;
UPDATE dish SET gross_margin = 0.80
WHERE price BETWEEN 16 AND 35 AND protein <= 8 AND carbohydrate >= 24;
UPDATE dish SET gross_margin = 0.68
WHERE price >= 68 AND carbohydrate >= 90;
UPDATE dish SET gross_margin = 0.62
WHERE price >= 38 AND protein >= 22;
UPDATE dish SET gross_margin = 0.55
WHERE protein >= 28 AND fat <= 20;
UPDATE dish SET gross_margin = 0.50
WHERE price <= 18 AND calories <= 220 AND protein <= 10;
UPDATE dish SET gross_margin = 0.85
WHERE price <= 22 AND protein <= 4 AND fat <= 8 AND calories <= 300;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recommendation_record' AND COLUMN_NAME = 'store_id') = 0,
    'ALTER TABLE recommendation_record ADD COLUMN store_id BIGINT COMMENT ''Store ID'' AFTER waiter_id',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recommendation_record' AND COLUMN_NAME = 'table_id') = 0,
    'ALTER TABLE recommendation_record ADD COLUMN table_id BIGINT COMMENT ''Table ID'' AFTER store_id',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recommendation_record' AND COLUMN_NAME = 'session_id') = 0,
    'ALTER TABLE recommendation_record ADD COLUMN session_id VARCHAR(50) COMMENT ''Dining session ID'' AFTER table_id',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

CREATE TABLE IF NOT EXISTS waiter_notification_event (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT 'Notification event ID',
    store_id BIGINT NOT NULL COMMENT 'Store ID',
    event_type VARCHAR(50) NOT NULL COMMENT 'Event type',
    payload_json TEXT NOT NULL COMMENT 'Notification payload JSON',
    status VARCHAR(20) DEFAULT 'PENDING' COMMENT 'Order status',
    waiter_id BIGINT DEFAULT NULL COMMENT '接单服务员ID',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_waiter_notification_id (id),
    INDEX idx_waiter_notification_store_time (store_id, create_time)
) COMMENT='Waiter notification outbox';

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'waiter_notification_event' AND COLUMN_NAME = 'status') = 0,
    'ALTER TABLE waiter_notification_event ADD COLUMN status VARCHAR(20) DEFAULT ''PENDING'' COMMENT ''Order status''',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'waiter_notification_event' AND COLUMN_NAME = 'waiter_id') = 0,
    'ALTER TABLE waiter_notification_event ADD COLUMN waiter_id BIGINT DEFAULT NULL COMMENT ''接单服务员ID'' AFTER payload_json',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recommendation_record' AND COLUMN_NAME = 'source_type') = 0,
    'ALTER TABLE recommendation_record ADD COLUMN source_type VARCHAR(20) DEFAULT ''WAITER_VOICE'' COMMENT ''CUSTOMER_SELF or WAITER_VOICE'' AFTER session_id',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recommendation_feedback' AND COLUMN_NAME = 'waiter_id' AND IS_NULLABLE = 'NO') > 0,
    'ALTER TABLE recommendation_feedback MODIFY COLUMN waiter_id BIGINT NULL COMMENT ''服务员ID''',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recommendation_feedback' AND COLUMN_NAME = 'source_type') = 0,
    'ALTER TABLE recommendation_feedback ADD COLUMN source_type VARCHAR(20) DEFAULT ''WAITER_VOICE'' COMMENT ''CUSTOMER_SELF or WAITER_VOICE'' AFTER waiter_id',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'recommendation_feedback' AND COLUMN_NAME = 'status') = 0,
    'ALTER TABLE recommendation_feedback ADD COLUMN status VARCHAR(20) DEFAULT ''CONFIRMED'' COMMENT ''PENDING / CONFIRMED / CANCELLED'' AFTER note',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

ALTER TABLE sys_user
    MODIFY COLUMN real_name VARCHAR(255) COMMENT 'Encrypted real name (enc:v1 AES-GCM)',
    MODIFY COLUMN phone VARCHAR(255) COMMENT 'Encrypted phone (enc:v1 AES-GCM)';

CREATE TABLE IF NOT EXISTS abnormal_table_clear_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '清台记录ID',
    store_id BIGINT NOT NULL COMMENT '门店ID',
    table_id BIGINT NOT NULL COMMENT '桌台ID',
    table_number VARCHAR(50) NOT NULL COMMENT '桌号',
    session_id VARCHAR(50) DEFAULT NULL COMMENT '关联就餐会话ID',
    customer_name VARCHAR(100) DEFAULT NULL COMMENT '就餐顾客姓名/称呼',
    customer_phone VARCHAR(50) DEFAULT NULL COMMENT '就餐顾客手机号',
    waiter_id BIGINT COMMENT '操作服务员ID',
    waiter_name VARCHAR(100) COMMENT '操作服务员姓名',
    reason VARCHAR(100) NOT NULL COMMENT '异常原因',
    remark VARCHAR(500) COMMENT '补充备注',
    unpaid_amount DECIMAL(10,2) DEFAULT 0.00 COMMENT '关联未结金额',
    order_summary TEXT DEFAULT NULL COMMENT '未付点餐菜品明细摘要',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '产生时间',
    INDEX idx_clear_log_store_time (store_id, created_at),
    INDEX idx_clear_log_table (table_id),
    INDEX idx_clear_log_session (session_id)
) COMMENT='异常清台审计与损失追溯日志表';

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'dining_session' AND COLUMN_NAME = 'party_size') = 0,
    'ALTER TABLE dining_session ADD COLUMN party_size INT NOT NULL DEFAULT 1 COMMENT ''Party size / 就餐人数 (1-10人)'' AFTER table_id',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'dish_review' AND COLUMN_NAME = 'overall_rating') = 0,
    'ALTER TABLE dish_review ADD COLUMN overall_rating INT DEFAULT 5 COMMENT ''就餐总体评分(1-5)'' AFTER rating',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'dish_review' AND COLUMN_NAME = 'service_rating') = 0,
    'ALTER TABLE dish_review ADD COLUMN service_rating INT DEFAULT 5 COMMENT ''服务评分(1-5)'' AFTER overall_rating',
    'SELECT 1'
);
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;


