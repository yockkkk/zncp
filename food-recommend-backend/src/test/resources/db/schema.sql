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

INSERT INTO dish_tag (id, tag_name, category, polarity, synonyms, description, status) VALUES
(1, '鲜美可口', 'FLAVOR', 1, '鲜美,鲜香,入味,鲜甜,清鲜,好吃', '菜品味道鲜美浓郁', 1),
(2, '咸淡适中', 'FLAVOR', 1, '不咸不淡,咸淡正好,味道刚好,调味适中', '调味均衡恰当', 1),
(3, '酸甜适口', 'FLAVOR', 1, '酸甜,开胃,酸甜适中,糖醋味足', '酸甜适宜，开胃爽口', 1),
(4, '酱香浓郁', 'FLAVOR', 1, '酱香,浓郁,香味浓,醇香', '酱料香浓醇厚', 1),
(5, '太咸', 'FLAVOR', -1, '偏咸,太咸了,齁咸,过咸,打死卖盐的', '盐分超标，口感过咸', 1),
(6, '太淡', 'FLAVOR', -1, '偏淡,没味道,寡淡,淡而无味,缺盐', '调味不足，味道过淡', 1),
(7, '油腻', 'FLAVOR', -1, '太油,油腻腻,大油,很腻,太肥', '油脂过量，口感厚重腻口', 1),
(8, '偏甜', 'FLAVOR', -1, '太甜,甜得发腻,过甜', '糖分过多，甜度偏高', 1),
(9, '外酥里嫩', 'TEXTURE', 1, '外脆里嫩,外酥内软,酥脆嫩滑,金黄酥脆', '表皮酥脆，内部鲜嫩', 1),
(10, '鲜嫩多汁', 'TEXTURE', 1, '鲜嫩,多汁,嫩滑,不柴,入口即化', '肉质多汁嫩滑', 1),
(11, '爽脆可口', 'TEXTURE', 1, '爽脆,清脆,脆爽,嘎嘣脆', '蔬菜或配料清脆爽口', 1),
(12, '软糯香甜', 'TEXTURE', 1, '软糯,软烂,糯叽叽,软绵', '口感软烂糯香', 1),
(13, '劲道有嚼劲', 'TEXTURE', 1, '劲道,筋道,有嚼劲,Q弹,弹牙', '面食或肉类富有弹性', 1),
(14, '肉质发柴', 'TEXTURE', -1, '太柴,肉柴,咬不动,干硬,发干', '烹饪过久肉质干硬', 1),
(15, '软烂无嚼劲', 'TEXTURE', -1, '太烂,软烂,糊成一团,没嚼头', '食材过软缺乏口感', 1),
(16, '麻辣鲜香', 'SPICE', 1, '麻辣过瘾,够味,川味正宗,香辣可口', '麻辣适度，香气扑鼻', 1),
(17, '微辣开胃', 'SPICE', 1, '微辣,辣度适中,微微辣,微辣下饭', '微辣温和开胃', 1),
(18, '不辣清爽', 'SPICE', 1, '不辣,无辣,清爽不燥', '完全不辣，清爽温和', 1),
(19, '过于辛辣', 'SPICE', -1, '太辣,特辣受不了,辣嗓子,暴辣', '辣度过高影响进食', 1),
(20, '毫无辣味', 'SPICE', -1, '不够辣,没有辣味,假川菜', '辣菜调味缺乏辣度', 1),
(21, '分量充足', 'PORTION', 1, '分量足,量大,实惠,吃得很饱,肉多', '分量实惠饱腹感强', 1),
(22, '性价比高', 'PORTION', 1, '划算,物超所值,便宜大碗,价格亲民', '价格与品质非常匹配', 1),
(23, '分量偏少', 'PORTION', -1, '量少,不够吃,分量小,分量不足', '菜量少不抵饱', 1),
(24, '盘大菜少', 'PORTION', -1, '盘子大菜少,肉少全是配菜,坑人', '有效食材占比偏低', 1),
(25, '锅气十足', 'TEMP', 1, '热气腾腾,锅气,镬气,现炒现出', '刚出锅热气升腾锅气足', 1),
(26, '火候恰当', 'TEMP', 1, '火候好,刚好熟,炒得透', '火候掌控恰到好处', 1),
(27, '上菜偏凉', 'TEMP', -1, '放凉了,温吞吞,菜凉了,不够热', '上桌时菜品已冷', 1),
(28, '火候过老', 'TEMP', -1, '炒老了,糊了,焦了,火大', '烹饪时间过长偏焦老', 1),
(29, '食材新鲜', 'FRESH', 1, '新鲜,现做,时令蔬菜,食材棒', '食材新鲜无异味', 1),
(30, '食材不新鲜', 'FRESH', -1, '不新鲜,有异味,发酸,变质,隔夜菜', '食材异味或不新鲜', 1);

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



