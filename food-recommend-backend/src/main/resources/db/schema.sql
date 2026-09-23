CREATE DATABASE IF NOT EXISTS food_recommend DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE food_recommend;

DROP TABLE IF EXISTS ai_conversation_message;
DROP TABLE IF EXISTS ai_long_term_memory;
DROP TABLE IF EXISTS dish_anomaly_log;
DROP TABLE IF EXISTS dish_tag_evolution;
DROP TABLE IF EXISTS dish_review_tag;
DROP TABLE IF EXISTS dish_review;
DROP TABLE IF EXISTS dish_tag;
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
    ingredients VARCHAR(255) DEFAULT NULL COMMENT '结构化配料标签',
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
    party_size INT NOT NULL DEFAULT 1 COMMENT 'Party size / 就餐人数 (1-10人)',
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
    repay_status VARCHAR(20) DEFAULT 'UNPAID' COMMENT '补缴状态: UNPAID/REPAID',
    repay_time DATETIME DEFAULT NULL COMMENT '补缴到账时间',
    repay_channel VARCHAR(50) DEFAULT NULL COMMENT '补缴渠道: WECHAT_ONLINE/OFFLINE_COUNTER',
    repay_operator VARCHAR(100) DEFAULT NULL COMMENT '补缴核销人',
    repay_amount DECIMAL(10,2) DEFAULT NULL COMMENT '补缴到账金额',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '产生时间',
    INDEX idx_clear_log_store_time (store_id, created_at),
    INDEX idx_clear_log_table (table_id),
    INDEX idx_clear_log_session (session_id)
) COMMENT='异常清台审计与损失追溯日志表';

-- ====================================================================
-- Milestone M1: 5 Review, Evolution & Anomaly Tables (MySQL 8.0)
-- ====================================================================

-- 1. 标准化菜品标签本体表
CREATE TABLE IF NOT EXISTS dish_tag (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '标签ID',
    tag_name VARCHAR(50) NOT NULL COMMENT '规范标签名称',
    category VARCHAR(20) NOT NULL COMMENT '维度类别：FLAVOR/TEXTURE/SPICE/PORTION/TEMP/FRESH',
    polarity TINYINT NOT NULL COMMENT '情感极性：1正向，-1负向，0中性',
    synonyms VARCHAR(500) DEFAULT NULL COMMENT '同义词/分词关键词（逗号分隔）',
    description VARCHAR(255) DEFAULT NULL COMMENT '标签描述',
    status TINYINT DEFAULT 1 COMMENT '状态：1启用，0停用',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uq_dish_tag_name (tag_name),
    INDEX idx_dish_tag_category_polarity (category, polarity)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='菜品标准化标签本体库';

-- 2. 顾客就餐后菜品评价表
CREATE TABLE IF NOT EXISTS dish_review (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '评价ID',
    session_id VARCHAR(50) DEFAULT NULL COMMENT '就餐会话ID',
    order_id BIGINT DEFAULT NULL COMMENT '关联通知事件/订单ID',
    store_id BIGINT NOT NULL COMMENT '门店ID',
    table_id BIGINT DEFAULT NULL COMMENT '餐桌ID',
    openid VARCHAR(100) DEFAULT NULL COMMENT '顾客微信OpenID',
    dish_id BIGINT NOT NULL COMMENT '菜品ID',
    rating TINYINT NOT NULL COMMENT '评分：1-5星',
    overall_rating INT DEFAULT 5 COMMENT '就餐总体评分(1-5)',
    service_rating INT DEFAULT 5 COMMENT '服务评分(1-5)',
    content TEXT COMMENT '顾客原始评价文本',
    audit_status VARCHAR(20) DEFAULT 'PENDING' COMMENT '审核/降噪状态：PENDING/APPROVED/REJECTED',
    feedback_type VARCHAR(20) DEFAULT 'CULINARY' COMMENT '反馈类型：CULINARY(菜品)/SERVICE(服务)/ENVIRONMENT(环境)/HYBRID(混合)/SPAM(垃圾广告)',
    filtered_reason VARCHAR(255) DEFAULT NULL COMMENT '降噪拦截原因',
    cleaned_content TEXT DEFAULT NULL COMMENT '去噪清洗后纯菜品评价内容',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '评价时间',
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    INDEX idx_dish_review_dish_time (dish_id, create_time),
    INDEX idx_dish_review_session (session_id),
    INDEX idx_dish_review_order (order_id),
    INDEX idx_dish_review_audit (audit_status, feedback_type),
    INDEX idx_dish_review_store (store_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='顾客就餐后菜品评价表';

-- 3. 评价-规范标签提取明细表
CREATE TABLE IF NOT EXISTS dish_review_tag (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '关联ID',
    review_id BIGINT NOT NULL COMMENT '评价ID',
    dish_id BIGINT NOT NULL COMMENT '菜品ID',
    tag_id BIGINT NOT NULL COMMENT '规范标签ID',
    tag_name VARCHAR(50) NOT NULL COMMENT '规范标签名称快照',
    category VARCHAR(20) NOT NULL COMMENT '维度类别：FLAVOR/TEXTURE/SPICE/PORTION/TEMP/FRESH',
    polarity TINYINT NOT NULL COMMENT '情感极性：1正向，-1负向',
    confidence DECIMAL(4,3) NOT NULL DEFAULT 1.000 COMMENT '置信度评分：0.000~1.000',
    snippet VARCHAR(255) DEFAULT NULL COMMENT '评价原文抽取证据片段',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '抽取时间',
    INDEX idx_review_tag_review (review_id),
    INDEX idx_review_tag_dish (dish_id, tag_id),
    INDEX idx_review_tag_tag (tag_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='评价抽取标签关联明细表';

-- 4. 菜品动态标签演化画像表
CREATE TABLE IF NOT EXISTS dish_tag_evolution (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '演化记录ID',
    dish_id BIGINT NOT NULL COMMENT '菜品ID',
    tag_id BIGINT NOT NULL COMMENT '规范标签ID',
    tag_name VARCHAR(50) NOT NULL COMMENT '标签名称快照',
    category VARCHAR(20) NOT NULL COMMENT '维度分类',
    polarity TINYINT NOT NULL COMMENT '情感极性：1正向，-1负向',
    raw_count INT DEFAULT 0 COMMENT '历史累计提及次数',
    positive_count INT DEFAULT 0 COMMENT '正向评价提及次数',
    negative_count INT DEFAULT 0 COMMENT '负向评价提及次数',
    recent_7d_count INT DEFAULT 0 COMMENT '近7天提及次数',
    decayed_weight DECIMAL(10,4) DEFAULT 0.0000 COMMENT '时间衰减动态综合权重',
    confidence_score DECIMAL(4,3) DEFAULT 0.000 COMMENT '平均置信度',
    last_review_time DATETIME DEFAULT NULL COMMENT '最近一次评价时间',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uq_dish_tag_evolution (dish_id, tag_id),
    INDEX idx_evolution_dish_weight (dish_id, decayed_weight),
    INDEX idx_evolution_dish_category (dish_id, category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='菜品动态标签演化画像表';

-- 5. 菜品异常监测与主厨改进建议日志表
CREATE TABLE IF NOT EXISTS dish_anomaly_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '异常日志ID',
    store_id BIGINT NOT NULL COMMENT '门店ID',
    dish_id BIGINT NOT NULL COMMENT '菜品ID',
    dish_name VARCHAR(100) NOT NULL COMMENT '菜品名称快照',
    anomaly_type VARCHAR(50) NOT NULL COMMENT '异常类型：NEGATIVE_SURGE(负向激增)/RATING_PLUNGE(评分骤降)/TASTE_DRIFT(口味漂移)',
    severity VARCHAR(20) DEFAULT 'MEDIUM' COMMENT '严重度：LOW/MEDIUM/HIGH/CRITICAL',
    metric_name VARCHAR(50) DEFAULT NULL COMMENT '指标名称',
    metric_value DECIMAL(10,2) DEFAULT NULL COMMENT '触发时指标数值',
    threshold_value DECIMAL(10,2) DEFAULT NULL COMMENT '告警阈值',
    trigger_reason VARCHAR(255) NOT NULL COMMENT '告警触发原因详情',
    chef_recommendation TEXT NOT NULL COMMENT '主厨调优改进建议',
    status VARCHAR(20) DEFAULT 'UNRESOLVED' COMMENT '状态：UNRESOLVED(待处理)/RESOLVED(已优化)/IGNORED(已忽略)',
    resolved_by BIGINT DEFAULT NULL COMMENT '处理人用户ID',
    resolution_note VARCHAR(500) DEFAULT NULL COMMENT '处理反馈备注',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '触发时间',
    resolve_time DATETIME DEFAULT NULL COMMENT '解决时间',
    INDEX idx_anomaly_store_status (store_id, status, create_time),
    INDEX idx_anomaly_dish (dish_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='菜品异常监测与主厨改进建议日志表';

-- ====================================================================
-- Copilot 记忆 (function-calling 智能体短期会话 + 跨会话长期记忆)
-- ====================================================================

CREATE TABLE IF NOT EXISTS ai_conversation_message (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '自增主键',
    conversation_id VARCHAR(64) NOT NULL COMMENT '会话ID',
    agent_type VARCHAR(20) NOT NULL COMMENT '智能体类型: bi/waiter',
    store_id BIGINT NOT NULL DEFAULT 1 COMMENT '门店ID',
    role VARCHAR(16) NOT NULL COMMENT 'user/assistant/tool',
    content TEXT NOT NULL COMMENT '消息内容',
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '消息时间',
    INDEX idx_coversation_time (conversation_id, agent_type, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Copilot 短期多轮会话消息（滚动窗口）';

CREATE TABLE IF NOT EXISTS ai_long_term_memory (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '自增主键',
    agent_type VARCHAR(20) NOT NULL COMMENT '智能体类型: bi/waiter',
    store_id BIGINT NOT NULL DEFAULT 1 COMMENT '门店ID',
    memory_key VARCHAR(64) NOT NULL DEFAULT 'default' COMMENT '记忆键',
    content TEXT NOT NULL COMMENT '蒸馏后长期记忆摘要',
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uq_agent_store_key (agent_type, store_id, memory_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Copilot 跨会话长期记忆摘要';

-- ====================================================================
-- Copilot 待确认动作（写操作审批框架）
-- 写操作先落 PENDING 记录并展示给店主确认，确认后才真正执行。
-- 不写 DROP：该表为新增，避免初始化脚本误删生产数据。
-- ====================================================================

CREATE TABLE IF NOT EXISTS copilot_pending_action (
    id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '自增主键',
    action_id VARCHAR(64) NOT NULL COMMENT '对外动作ID(UUID)，前端确认时回传',
    store_id BIGINT NOT NULL DEFAULT 1 COMMENT '门店ID',
    owner_id BIGINT DEFAULT NULL COMMENT '发起人用户ID，确认时校验属主防越权',
    conversation_id VARCHAR(64) DEFAULT NULL COMMENT '来源会话ID',
    action_type VARCHAR(40) NOT NULL COMMENT '动作类型 IMPORT_DISHES/DELETE_DISH/...',
    payload_json TEXT COMMENT '变更载荷JSON，执行时解析',
    summary VARCHAR(500) DEFAULT NULL COMMENT '给店主看的一句话变更摘要',
    risk_level VARCHAR(16) NOT NULL DEFAULT 'NORMAL' COMMENT 'HIGH/NORMAL',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/EXECUTED/CANCELLED/EXPIRED',
    created_at DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    expire_at DATETIME NOT NULL COMMENT '过期时间，过期后拒绝确认',
    executed_at DATETIME DEFAULT NULL COMMENT '执行时间',
    result_json TEXT COMMENT '执行结果JSON，留痕审计',
    UNIQUE KEY uq_pending_action_id (action_id),
    INDEX idx_pending_action_owner_status (owner_id, status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='Copilot 待确认写操作（审批框架）';


