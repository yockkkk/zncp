-- ==============================================================================
-- 纯净测试环境重置脚本 (clean_test_db.sql)
-- 作用：一键清空所有历史流水与假数据（包括订单、会话、评价、异常日志等），
--       保留门店、餐桌、菜品分类、菜品库以及系统用户基础数据，支持从 0 单开始逐步自测。
-- ==============================================================================

USE food_recommend;

-- 1. 清空就餐会话与成员记录
DELETE FROM dining_session_member;
DELETE FROM dining_session;

-- 2. 清空所有点单与通知事件流水
DELETE FROM waiter_notification_event;

-- 3. 清空 AI 推荐历史与采纳反馈明细及顾客识别画像
DELETE FROM recommendation_feedback;
DELETE FROM customer_profile;
DELETE FROM recommendation_record;

-- 4. 清空异常清台与跑单损耗日志及菜品异常日志
DELETE FROM abnormal_table_clear_log;
DELETE FROM dish_anomaly_log;

-- 5. 清空菜品评价与动态标签演化历史
DELETE FROM dish_review_tag;
DELETE FROM dish_review;
DELETE FROM dish_tag_evolution;

-- 6. 清空 AI 对话、待确认动作、长期记忆与索引队列
DELETE FROM copilot_pending_action;
DELETE FROM ai_conversation_message;
DELETE FROM ai_long_term_memory;
DELETE FROM feedback_index_dlq;

-- 7. 清空顾客画像档案
DELETE FROM customer_global_profile;

-- 8. 重置所有餐桌状态为空闲 (0)，清空当前会话引用
UPDATE store_table SET status = 0, current_session_id = NULL WHERE store_id = 1;

-- 9. 规范认证服务员与管理员账号（密码统一为 123456，管理员为 admin123），清理历史测试微信账号
DELETE FROM sys_user WHERE role = 'CUSTOMER';
UPDATE sys_user SET status = 1, openid = NULL WHERE role IN ('WAITER', 'OWNER', 'ADMIN');

-- 10. 重置在售菜品库存为 100，销量重置为 0，方便纯净自测从零开始不断加单
UPDATE dish SET stock = 100, sales = 0 WHERE status = 1;
