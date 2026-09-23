-- H2 compatible schema for testing
-- This is used by @Sql annotation or in-memory initialization

DROP TABLE IF EXISTS copilot_pending_action;
DROP TABLE IF EXISTS abnormal_table_clear_log;
DROP TABLE IF EXISTS feedback_index_dlq;
DROP TABLE IF EXISTS recommendation_feedback;
DROP TABLE IF EXISTS waiter_notification_event;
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
DROP TABLE IF EXISTS dish_anomaly_log;
DROP TABLE IF EXISTS dish_tag_evolution;
DROP TABLE IF EXISTS dish_review_tag;
DROP TABLE IF EXISTS dish_review;
DROP TABLE IF EXISTS dish_tag;
DROP TABLE IF EXISTS ai_conversation_message;
DROP TABLE IF EXISTS ai_long_term_memory;

CREATE TABLE dish (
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
    ingredients VARCHAR(255) DEFAULT NULL COMMENT '结构化配料标签',
    image_url VARCHAR(500) COMMENT '菜品图片',
    description TEXT COMMENT '菜品描述',
    sales INT DEFAULT 0 COMMENT '销量',
    stock INT DEFAULT 999 COMMENT '库存',
    status TINYINT DEFAULT 1 COMMENT '状态：1上架，0下架',
    vector_status TINYINT DEFAULT 0 COMMENT '向量状态：0未生成，1已生成',
    gross_margin DECIMAL(5,2) DEFAULT 0.60 COMMENT '毛利率',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP
) COMMENT='菜品表';

CREATE TABLE recommendation_record (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '推荐记录ID',
    user_id BIGINT COMMENT '用户ID，可为空',
    phone VARCHAR(20) DEFAULT NULL COMMENT '顾客手机号',
    waiter_id BIGINT COMMENT '发起推荐的服务员ID',
    source_type VARCHAR(20) DEFAULT 'WAITER_VOICE' COMMENT 'CUSTOMER_SELF or WAITER_VOICE',
    store_id BIGINT COMMENT '门店ID',
    table_id BIGINT COMMENT '桌位ID',
    session_id VARCHAR(50) COMMENT '就餐会话ID',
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

CREATE TABLE prompt_template (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    code VARCHAR(100) NOT NULL COMMENT '提示词编码',
    name VARCHAR(100) COMMENT '提示词名称',
    content TEXT NOT NULL COMMENT '提示词内容',
    type VARCHAR(50) COMMENT '类型：vision/recommend/rerank',
    status TINYINT DEFAULT 1 COMMENT '状态：1启用，0禁用',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP
) COMMENT='系统提示词表';

CREATE TABLE customer_profile (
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

CREATE TABLE sys_user (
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
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP
) COMMENT='系统用户表';

CREATE TABLE store (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    merchant_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    address VARCHAR(255),
    phone VARCHAR(255),
    status TINYINT DEFAULT 1,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE store_table (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    store_id BIGINT NOT NULL,
    table_number VARCHAR(50) NOT NULL,
    qr_code_url VARCHAR(500),
    current_session_id VARCHAR(50),
    status TINYINT DEFAULT 0,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE dining_session (
    id VARCHAR(50) PRIMARY KEY,
    store_id BIGINT NOT NULL,
    table_id BIGINT NOT NULL,
    party_size INT NOT NULL DEFAULT 1,
    status VARCHAR(20) DEFAULT 'ACTIVE',
    accumulated_tags_json TEXT,
    is_recommendation_ready TINYINT DEFAULT 0,
    recommendation_record_id BIGINT,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE dining_session_member (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    session_id VARCHAR(50) NOT NULL,
    openid VARCHAR(100) NOT NULL,
    phone VARCHAR(255),
    nick_name VARCHAR(100),
    avatar_url VARCHAR(500),
    role VARCHAR(20) DEFAULT 'MEMBER',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE customer_global_profile (
    openid VARCHAR(100) PRIMARY KEY,
    unionid VARCHAR(100),
    phone VARCHAR(255),
    real_name VARCHAR(255),
    avoid_ingredients VARCHAR(500),
    allergens VARCHAR(500),
    diseases VARCHAR(500),
    diet_lifestyles VARCHAR(500),
    accumulated_tastes_json TEXT,
    privacy_accepted TINYINT DEFAULT 0,
    consent_version VARCHAR(50),
    consent_time DATETIME,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE recommendation_feedback (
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

CREATE TABLE feedback_index_dlq (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    record_id BIGINT NOT NULL,
    error TEXT,
    retry_count INT DEFAULT 0,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_record_id (record_id)
);

CREATE TABLE waiter_notification_event (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    store_id BIGINT NOT NULL,
    event_type VARCHAR(50) NOT NULL,
    payload_json TEXT NOT NULL,
    status VARCHAR(20) DEFAULT 'PENDING',
    waiter_id BIGINT DEFAULT NULL,
    session_id VARCHAR(50) DEFAULT NULL,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_waiter_notification_store_time (store_id, create_time)
);

CREATE TABLE abnormal_table_clear_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    store_id BIGINT NOT NULL,
    table_id BIGINT NOT NULL,
    table_number VARCHAR(50) NOT NULL,
    session_id VARCHAR(50),
    customer_name VARCHAR(100),
    customer_phone VARCHAR(50),
    waiter_id BIGINT,
    waiter_name VARCHAR(100),
    reason VARCHAR(100) NOT NULL,
    remark VARCHAR(500),
    unpaid_amount DECIMAL(10,2) DEFAULT 0.00,
    order_summary TEXT,
    repay_status VARCHAR(20) DEFAULT 'UNPAID',
    repay_time DATETIME DEFAULT NULL,
    repay_channel VARCHAR(50) DEFAULT NULL,
    repay_operator VARCHAR(100) DEFAULT NULL,
    repay_amount DECIMAL(10,2) DEFAULT NULL,
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- ====================================================================
-- Milestone M1: 5 Review, Evolution & Anomaly Tables (H2 Compatible)
-- ====================================================================

CREATE TABLE dish_tag (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    tag_name VARCHAR(50) NOT NULL,
    category VARCHAR(20) NOT NULL,
    polarity TINYINT NOT NULL,
    synonyms VARCHAR(500) DEFAULT NULL,
    description VARCHAR(255) DEFAULT NULL,
    status TINYINT DEFAULT 1,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_dish_tag_name (tag_name),
    INDEX idx_dish_tag_category_polarity (category, polarity)
);

CREATE TABLE dish_review (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    session_id VARCHAR(50) DEFAULT NULL,
    order_id BIGINT DEFAULT NULL,
    store_id BIGINT NOT NULL,
    table_id BIGINT DEFAULT NULL,
    openid VARCHAR(100) DEFAULT NULL,
    dish_id BIGINT NOT NULL,
    rating TINYINT NOT NULL,
    overall_rating INT DEFAULT 5,
    service_rating INT DEFAULT 5,
    content TEXT,
    audit_status VARCHAR(20) DEFAULT 'PENDING',
    feedback_type VARCHAR(20) DEFAULT 'CULINARY',
    filtered_reason VARCHAR(255) DEFAULT NULL,
    cleaned_content TEXT DEFAULT NULL,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_dish_review_dish_time (dish_id, create_time),
    INDEX idx_dish_review_session (session_id),
    INDEX idx_dish_review_order (order_id),
    INDEX idx_dish_review_audit (audit_status, feedback_type),
    INDEX idx_dish_review_store (store_id, create_time)
);

CREATE TABLE dish_review_tag (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    review_id BIGINT NOT NULL,
    dish_id BIGINT NOT NULL,
    tag_id BIGINT NOT NULL,
    tag_name VARCHAR(50) NOT NULL,
    category VARCHAR(20) NOT NULL,
    polarity TINYINT NOT NULL,
    confidence DECIMAL(4,3) NOT NULL DEFAULT 1.000,
    snippet VARCHAR(255) DEFAULT NULL,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_review_tag_review (review_id),
    INDEX idx_review_tag_dish (dish_id, tag_id),
    INDEX idx_review_tag_tag (tag_id)
);

CREATE TABLE dish_tag_evolution (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    dish_id BIGINT NOT NULL,
    tag_id BIGINT NOT NULL,
    tag_name VARCHAR(50) NOT NULL,
    category VARCHAR(20) NOT NULL,
    polarity TINYINT NOT NULL,
    raw_count INT DEFAULT 0,
    positive_count INT DEFAULT 0,
    negative_count INT DEFAULT 0,
    recent_7d_count INT DEFAULT 0,
    decayed_weight DECIMAL(10,4) DEFAULT 0.0000,
    confidence_score DECIMAL(4,3) DEFAULT 0.000,
    last_review_time DATETIME DEFAULT NULL,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_dish_tag_evolution (dish_id, tag_id),
    INDEX idx_evolution_dish_weight (dish_id, decayed_weight),
    INDEX idx_evolution_dish_category (dish_id, category)
);

CREATE TABLE dish_anomaly_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    store_id BIGINT NOT NULL,
    dish_id BIGINT NOT NULL,
    dish_name VARCHAR(100) NOT NULL,
    anomaly_type VARCHAR(50) NOT NULL,
    severity VARCHAR(20) DEFAULT 'MEDIUM',
    metric_name VARCHAR(50) DEFAULT NULL,
    metric_value DECIMAL(10,2) DEFAULT NULL,
    threshold_value DECIMAL(10,2) DEFAULT NULL,
    trigger_reason VARCHAR(255) NOT NULL,
    chef_recommendation TEXT NOT NULL,
    status VARCHAR(20) DEFAULT 'UNRESOLVED',
    resolved_by BIGINT DEFAULT NULL,
    resolution_note VARCHAR(500) DEFAULT NULL,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    resolve_time DATETIME DEFAULT NULL,
    INDEX idx_anomaly_store_status (store_id, status, create_time),
    INDEX idx_anomaly_dish (dish_id, create_time)
);

CREATE TABLE ai_conversation_message (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    conversation_id VARCHAR(64) NOT NULL,
    agent_type VARCHAR(20) NOT NULL,
    store_id BIGINT NOT NULL DEFAULT 1,
    role VARCHAR(16) NOT NULL,
    content TEXT NOT NULL,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_coversation_time (conversation_id, agent_type, create_time)
);

CREATE TABLE ai_long_term_memory (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    agent_type VARCHAR(20) NOT NULL,
    store_id BIGINT NOT NULL DEFAULT 1,
    memory_key VARCHAR(64) NOT NULL DEFAULT 'default',
    content TEXT NOT NULL,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uq_agent_store_key (agent_type, store_id, memory_key)
);

CREATE TABLE copilot_pending_action (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    action_id VARCHAR(64) NOT NULL,
    store_id BIGINT NOT NULL DEFAULT 1,
    owner_id BIGINT DEFAULT NULL,
    conversation_id VARCHAR(64) DEFAULT NULL,
    action_type VARCHAR(40) NOT NULL,
    payload_json TEXT,
    summary VARCHAR(500) DEFAULT NULL,
    risk_level VARCHAR(16) NOT NULL DEFAULT 'NORMAL',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
    expire_at DATETIME NOT NULL,
    executed_at DATETIME DEFAULT NULL,
    result_json TEXT,
    UNIQUE KEY uq_pending_action_id (action_id)
);



