CREATE DATABASE IF NOT EXISTS food_recommend DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE food_recommend;

DROP TABLE IF EXISTS abnormal_table_clear_log;
DROP TABLE IF EXISTS waiter_notification_event;
DROP TABLE IF EXISTS feedback_index_dlq;
DROP TABLE IF EXISTS recommendation_feedback;
DROP TABLE IF EXISTS dining_session_member;
DROP TABLE IF EXISTS dining_session;
DROP TABLE IF EXISTS customer_global_profile;
DROP TABLE IF EXISTS store_table;
DROP TABLE IF EXISTS store;
DROP TABLE IF EXISTS customer_profile;
DROP TABLE IF EXISTS prompt_template;
DROP TABLE IF EXISTS recommendation_record;
DROP TABLE IF EXISTS sys_user;
DROP TABLE IF EXISTS dish;

CREATE TABLE IF NOT EXISTS dish (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '菜品ID',
    name VARCHAR(100) NOT NULL COMMENT '菜品名称',
    category VARCHAR(50) COMMENT '菜品分类',
    price DECIMAL(10,2) COMMENT '价格',
    calories INT COMMENT '热量，单位kcal',
    protein DECIMAL(10,2) COMMENT '蛋白质，单位g',
    fat DECIMAL(10,2) COMMENT '脂肪，单位g',
    carbohydrate DECIMAL(10,2) COMMENT '碳水，单位g',
    taste VARCHAR(100) COMMENT '口味，例如清淡、麻辣、酸甜',
    suitable_people VARCHAR(255) COMMENT '适合人群',
    scene VARCHAR(255) COMMENT '推荐场景',
    tags VARCHAR(255) COMMENT '菜品标签',
    image_url VARCHAR(500) COMMENT '菜品图片',
    description TEXT COMMENT '菜品描述',
    sales INT DEFAULT 0 COMMENT '销量',
    stock INT DEFAULT 999 COMMENT '库存',
    status TINYINT DEFAULT 1 COMMENT '状态：1上架，0下架',
    vector_status TINYINT DEFAULT 0 COMMENT '向量状态：0未生成，1已生成',
    gross_margin DECIMAL(5,2) DEFAULT 0.60 COMMENT '毛利率',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) COMMENT='菜品表';

CREATE TABLE IF NOT EXISTS recommendation_record (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '推荐记录ID',
    user_id BIGINT COMMENT '用户ID，可为空',
    phone VARCHAR(20) DEFAULT NULL COMMENT '顾客手机号',
    waiter_id BIGINT COMMENT '发起推荐的服务员ID',
    store_id BIGINT COMMENT '门店ID',
    table_id BIGINT COMMENT '桌位ID',
    session_id VARCHAR(50) COMMENT '就餐会话ID',
    source_type VARCHAR(20) DEFAULT 'WAITER_VOICE' COMMENT 'CUSTOMER_SELF or WAITER_VOICE',
    image_url VARCHAR(500) COMMENT '用户上传图片地址',
    video_url VARCHAR(500) COMMENT '用户上传视频地址',
    scene_image_url VARCHAR(500) COMMENT '场景图片URL（可选）',
    tag_input_json TEXT COMMENT '标签面板输入JSON',
    user_profile_json TEXT COMMENT 'AI分析出的用户画像JSON',
    query_text TEXT COMMENT '生成的推荐查询文本',
    recommended_dish_ids VARCHAR(500) COMMENT '推荐菜品ID列表',
    result_json TEXT COMMENT '最终推荐结果JSON',
    script_result_json TEXT COMMENT '话术生成结果JSON',
    adopted TINYINT DEFAULT 0 COMMENT '是否被采纳：1是，0否',
    adopted_dish_id BIGINT COMMENT '被采纳的具体菜品ID',
    adopted_quantity INT DEFAULT 1 COMMENT '采纳数量',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP
) COMMENT='推荐记录表';

CREATE TABLE IF NOT EXISTS prompt_template (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    code VARCHAR(100) NOT NULL COMMENT '提示词编码',
    name VARCHAR(100) COMMENT '提示词名称',
    content TEXT NOT NULL COMMENT '提示词内容',
    type VARCHAR(50) COMMENT '类型：vision/recommend/rerank',
    status TINYINT DEFAULT 1 COMMENT '状态：1启用，0禁用',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) COMMENT='系统提示词表';

CREATE TABLE IF NOT EXISTS customer_profile (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    record_id BIGINT COMMENT '推荐记录ID',
    age_range VARCHAR(50) COMMENT '年龄段',
    people_count INT COMMENT '用餐人数',
    consumption_level VARCHAR(50) COMMENT '消费能力等级',
    dining_scene VARCHAR(100) COMMENT '用餐场景',
    preference_tags VARCHAR(255) COMMENT '偏好标签',
    health_goal VARCHAR(100) COMMENT '健康目标',
    raw_result_json TEXT COMMENT 'AI原始分析结果',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP
) COMMENT='顾客画像表';

CREATE TABLE IF NOT EXISTS sys_user (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    username VARCHAR(50) NOT NULL UNIQUE COMMENT '登录名',
    password VARCHAR(255) NOT NULL COMMENT 'BCrypt加密密码',
    real_name VARCHAR(255) COMMENT '真实姓名',
    role VARCHAR(20) NOT NULL COMMENT '角色：WAITER/OWNER',
    phone VARCHAR(255) COMMENT '手机号',
    openid VARCHAR(100) COMMENT '微信openid',
    unionid VARCHAR(100) COMMENT '微信unionid',
    status TINYINT DEFAULT 1 COMMENT '状态：1启用，0禁用',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) COMMENT='系统用户表';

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
    status VARCHAR(20) DEFAULT 'ACTIVE' COMMENT 'ACTIVE/PAID/COMPLETED/ABNORMAL_CLEARED',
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

CREATE TABLE IF NOT EXISTS recommendation_feedback (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    record_id BIGINT NOT NULL COMMENT '推荐记录ID',
    waiter_id BIGINT NULL COMMENT '服务员ID',
    source_type VARCHAR(20) DEFAULT 'WAITER_VOICE' COMMENT 'CUSTOMER_SELF or WAITER_VOICE',
    adopted_dish_id BIGINT COMMENT '被采纳菜品ID',
    quantity INT DEFAULT 1 COMMENT '采纳数量',
    rating TINYINT COMMENT '1-5星评分',
    note VARCHAR(500) COMMENT '反馈备注',
    status VARCHAR(20) DEFAULT 'CONFIRMED' COMMENT 'PENDING / CONFIRMED / CANCELLED',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_record (record_id),
    INDEX idx_waiter (waiter_id)
) COMMENT='推荐反馈表';

CREATE TABLE IF NOT EXISTS feedback_index_dlq (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    record_id BIGINT NOT NULL,
    error TEXT,
    retry_count INT DEFAULT 0,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_record_id (record_id)
);

CREATE TABLE IF NOT EXISTS waiter_notification_event (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT 'Notification event ID',
    store_id BIGINT NOT NULL COMMENT 'Store ID',
    event_type VARCHAR(50) NOT NULL COMMENT 'Event type',
    payload_json TEXT NOT NULL COMMENT 'Notification payload JSON',
    status VARCHAR(20) DEFAULT 'PENDING' COMMENT 'Order status',
    waiter_id BIGINT DEFAULT NULL COMMENT '接单服务员ID',
    session_id VARCHAR(50) DEFAULT NULL COMMENT 'Session ID',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_waiter_notification_id (id),
    INDEX idx_waiter_notification_store_time (store_id, create_time)
) COMMENT='Waiter notification outbox';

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

