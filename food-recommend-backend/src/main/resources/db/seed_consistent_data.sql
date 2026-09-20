-- ==============================================================================
-- 全链路业务数据一致性体系重塑种子脚本 (seed_consistent_data.sql)
-- 包含：系统用户、桌位状态、顾客画像、开台会话、AI配餐、后厨KDS工单、
--       四端一致营收对账、异常清台溯源、顾客风味评价与菜品标签动态自进化
-- ==============================================================================

USE food_recommend;

-- 1. 规范与重置服务员及用户角色（严格锁定 3 位认证服务员，密码统一为 123456，管理员为 admin123）
UPDATE sys_user SET role = 'CUSTOMER' WHERE username LIKE 'wx_%';
UPDATE sys_user SET openid = NULL WHERE role IN ('WAITER', 'OWNER', 'ADMIN');

INSERT INTO sys_user (id, username, password, real_name, role, phone, openid, status, create_time, update_time) VALUES
(1, 'admin', '$2b$12$wDSW/pImkA5E/icwDefrQux0jZ0IGi4Bki4zcfO4hvC/w6B3Vz.Me', '系统管理员', 'OWNER', NULL, NULL, 1, '2026-09-01 00:00:00', NOW())
ON DUPLICATE KEY UPDATE role='OWNER', status=1, openid=NULL;

-- 密码统一使用 BCrypt 加密的 123456: $2a$10$rfIF28VhcMJWAV6kq1aiT.xn77Q9GScDOeh/JisssvhvlQ3Uk/P9q
INSERT INTO sys_user (id, username, password, real_name, role, phone, openid, status, create_time, update_time) VALUES
(2, 'waiter', '$2a$10$rfIF28VhcMJWAV6kq1aiT.xn77Q9GScDOeh/JisssvhvlQ3Uk/P9q', '服务员阿强', 'WAITER', '13800001111', NULL, 1, '2026-09-01 00:00:00', NOW()),
(3, 'waiter_li', '$2a$10$rfIF28VhcMJWAV6kq1aiT.xn77Q9GScDOeh/JisssvhvlQ3Uk/P9q', '服务员小李', 'WAITER', '13900002222', NULL, 1, '2026-09-01 00:00:00', NOW()),
(7, 'waiter1', '$2a$10$rfIF28VhcMJWAV6kq1aiT.xn77Q9GScDOeh/JisssvhvlQ3Uk/P9q', '服务员一号', 'WAITER', '13800000001', NULL, 1, '2026-09-01 00:00:00', NOW())
ON DUPLICATE KEY UPDATE password=VALUES(password), role='WAITER', status=1, openid=NULL;

-- 2. 彻底清理历史割裂与旧 mock 数据
DELETE FROM customer_profile;
DELETE FROM customer_global_profile;
DELETE FROM dining_session_member;
DELETE FROM dining_session;
DELETE FROM recommendation_feedback;
DELETE FROM recommendation_record;
DELETE FROM waiter_notification_event;
DELETE FROM abnormal_table_clear_log;
DELETE FROM dish_review_tag;
DELETE FROM dish_review;
DELETE FROM dish_tag_evolution;

-- 3. 重置并规范桌台状态（A02、A03、V01 为在途就餐占用，其余全部为空闲）
UPDATE store_table SET status = 0 WHERE store_id = 1;
UPDATE store_table SET status = 1 WHERE store_id = 1 AND table_number IN ('A02', 'A03', 'V01');

-- 4. 真实留资顾客画像档案 (customer_global_profile)
-- 包含 8 位不同饮食偏好的典型顾客以及当前测试用户
INSERT INTO customer_global_profile (openid, phone, real_name, avoid_ingredients, allergens, diet_lifestyles, privacy_accepted, create_time, update_time) VALUES
('o69x_11cz2TaGZXSJWe4zUkPEUpA', '15570917897', '微信顾客(当前测试)', '无', '无', '大众口味,家常便饭,减脂轻食', 1, '2026-09-10 10:00:00', NOW()),
('o_zhang_fitness', '13811110001', '张健身', '肥肉,动物油脂', '无', '健身,减脂,高蛋白', 1, '2026-09-10 10:00:00', NOW()),
('o_wang_business', '13811110002', '王总', '香菜', '无', '商务宴请,精致少油', 1, '2026-09-11 11:30:00', NOW()),
('o_li_family', '13811110003', '李姐', '辣椒,胡椒', '芒果', '家庭亲子,少盐清淡,儿童餐', 1, '2026-09-12 12:00:00', NOW()),
('o_liu_spicy', '13811110004', '刘同学', '无', '无', '重口味,无辣不欢,川湘菜', 1, '2026-09-13 18:00:00', NOW()),
('o_zhao_vegan', '13811110005', '赵先生', '肉类,海鲜', '花生', '素食达人,低卡养生', 1, '2026-09-14 09:30:00', NOW()),
('o_sun_value', '13811110006', '孙同学', '无', '无', '学生党,性价比,米饭套餐', 1, '2026-09-15 12:15:00', NOW()),
('o_chen_tea', '13811110007', '陈小姐', '无', '乳糖轻度不耐', '下午茶,果汁轻食,少糖', 1, '2026-09-16 15:20:00', NOW()),
('o_zhou_regular', '13811110008', '周先生', '生葱,生蒜', '无', '老顾客,家常菜,滋补汤品', 1, '2026-09-17 18:30:00', NOW())
ON DUPLICATE KEY UPDATE real_name=VALUES(real_name), phone=VALUES(phone), diet_lifestyles=VALUES(diet_lifestyles);

-- 5. 插入 15 笔历史已结账归档闭环数据（全链路强关联：Session -> Member -> Record -> Feedback -> Event -> Review）
-- 阿强 (waiter_id=2): 5单，累计 418.00 元
-- 小李 (waiter_id=3): 5单，累计 385.00 元
-- 一号 (waiter_id=7): 5单，累计 397.00 元
-- 总营业流水: 1200.00 元

-- [历史单 1] 阿强服务 · 张健身 & 当前测试顾客 · A01桌 · 鸡胸肉沙拉(28) + 虾仁蔬菜饭(30) = 58元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_001', 1, 1, 2, 'PAID', '2026-09-18 12:10:00', '2026-09-18 13:05:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_001', 'o_zhang_fitness', '13811110001', '张健身', 'OWNER_MEMBER', '2026-09-18 12:10:00'),
       ('sess_hist_001', 'o69x_11cz2TaGZXSJWe4zUkPEUpA', '15570917897', '微信顾客(当前测试)', 'MEMBER', '2026-09-18 12:10:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (101, 'sess_hist_001', 1, 1, 2, '减脂餐，高蛋白低热量双人餐', '1,2,5', 1, 1, 1, '2026-09-18 12:12:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (101, 2, 1, 1, 5, 'COMPLETED', '2026-09-18 12:15:00'),
       (101, 2, 2, 1, 5, 'COMPLETED', '2026-09-18 12:15:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (101, 1, 'CUSTOMER_ORDER', 'COMPLETED', 2, 'sess_hist_001',
'{"orderId":101,"sessionId":"sess_hist_001","openid":"o_zhang_fitness","partySize":2,"tableId":1,"tableNumber":"A01","waiterId":2,"status":"COMPLETED","totalAmount":58.00,"totalQuantity":2,"createTime":"2026-09-18 12:15:00","items":[{"dishId":1,"name":"鸡胸肉沙拉","dishName":"鸡胸肉沙拉","price":28.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":2,"name":"虾仁蔬菜饭","dishName":"虾仁蔬菜饭","price":30.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-18 12:15:00');

-- [历史单 2] 小李服务 · 王总 · V01包厢 · 牛排饭(45) + 黑椒牛柳饭(29) + 鲜榨橙汁(15) = 89元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_002', 1, 7, 2, 'PAID', '2026-09-18 18:30:00', '2026-09-18 19:40:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_002', 'o_wang_business', '13811110002', '王总', 'OWNER_MEMBER', '2026-09-18 18:30:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (102, 'sess_hist_002', 1, 7, 3, '优质高蛋白商务正餐', '8,42,45', 1, 8, 1, '2026-09-18 18:32:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (102, 3, 8, 1, 5, 'COMPLETED', '2026-09-18 18:35:00'),
       (102, 3, 42, 1, 5, 'COMPLETED', '2026-09-18 18:35:00'),
       (102, 3, 45, 1, 5, 'COMPLETED', '2026-09-18 18:35:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (102, 1, 'CUSTOMER_ORDER', 'COMPLETED', 3, 'sess_hist_002',
'{"orderId":102,"sessionId":"sess_hist_002","openid":"o_wang_business","partySize":2,"tableId":7,"tableNumber":"V01","waiterId":3,"status":"COMPLETED","totalAmount":89.00,"totalQuantity":3,"createTime":"2026-09-18 18:35:00","items":[{"dishId":8,"name":"牛排饭","dishName":"牛排饭","price":45.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":42,"name":"黑椒牛柳饭","dishName":"黑椒牛柳饭","price":29.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":45,"name":"鲜榨橙汁","dishName":"鲜榨橙汁","price":15.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-18 18:35:00');

-- [历史单 3] 一号服务 · 李姐 · A03桌 · 四人家庭套餐(128) = 128元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_003', 1, 3, 4, 'PAID', '2026-09-19 11:45:00', '2026-09-19 12:50:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_003', 'o_li_family', '13811110003', '李姐', 'OWNER_MEMBER', '2026-09-19 11:45:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (103, 'sess_hist_003', 1, 3, 7, '家庭聚餐四人丰富套餐', '47,135', 1, 47, 1, '2026-09-19 11:48:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (103, 7, 47, 1, 5, 'COMPLETED', '2026-09-19 11:50:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (103, 1, 'CUSTOMER_ORDER', 'COMPLETED', 7, 'sess_hist_003',
'{"orderId":103,"sessionId":"sess_hist_003","openid":"o_li_family","partySize":4,"tableId":3,"tableNumber":"A03","waiterId":7,"status":"COMPLETED","totalAmount":128.00,"totalQuantity":1,"createTime":"2026-09-19 11:50:00","items":[{"dishId":47,"name":"四人家庭套餐","dishName":"四人家庭套餐","price":128.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-19 11:50:00');

-- [历史单 4] 阿强服务 · 刘同学 · A05桌 · 水煮鱼(48) + 番茄炒蛋(16) + 珍珠奶茶(18) = 82元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_004', 1, 5, 2, 'PAID', '2026-09-19 18:20:00', '2026-09-19 19:15:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_004', 'o_liu_spicy', '13811110004', '刘同学', 'OWNER_MEMBER', '2026-09-19 18:20:00'),
       ('sess_hist_004', 'o69x_11cz2TaGZXSJWe4zUkPEUpA', '15570917897', '微信顾客(当前测试)', 'MEMBER', '2026-09-19 18:20:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (104, 'sess_hist_004', 1, 5, 2, '麻辣开胃，聚餐下饭菜品', '14,9,114', 1, 14, 1, '2026-09-19 18:22:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (104, 2, 14, 1, 5, 'COMPLETED', '2026-09-19 18:25:00'),
       (104, 2, 9, 1, 5, 'COMPLETED', '2026-09-19 18:25:00'),
       (104, 2, 114, 1, 5, 'COMPLETED', '2026-09-19 18:25:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (104, 1, 'CUSTOMER_ORDER', 'COMPLETED', 2, 'sess_hist_004',
'{"orderId":104,"sessionId":"sess_hist_004","openid":"o_liu_spicy","partySize":2,"tableId":5,"tableNumber":"A05","waiterId":2,"status":"COMPLETED","totalAmount":82.00,"totalQuantity":3,"createTime":"2026-09-19 18:25:00","items":[{"dishId":14,"name":"水煮鱼","dishName":"水煮鱼","price":48.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":9,"name":"番茄炒蛋","dishName":"番茄炒蛋","price":16.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":114,"name":"珍珠奶茶","dishName":"珍珠奶茶","price":18.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-19 18:25:00');

-- [历史单 5] 小李服务 · 赵先生 · A06桌 · 清炒时蔬(16) + 素食拼盘(28) + 柠檬薄荷水(10) = 54元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_005', 1, 6, 1, 'PAID', '2026-09-19 12:40:00', '2026-09-19 13:20:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_005', 'o_zhao_vegan', '13811110005', '赵先生', 'OWNER_MEMBER', '2026-09-19 12:40:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (105, 'sess_hist_005', 1, 6, 3, '素食单人午餐，清淡低卡', '57,58,47', 1, 57, 1, '2026-09-19 12:42:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (105, 3, 57, 1, 5, 'COMPLETED', '2026-09-19 12:45:00'),
       (105, 3, 58, 1, 5, 'COMPLETED', '2026-09-19 12:45:00'),
       (105, 3, 47, 1, 5, 'COMPLETED', '2026-09-19 12:45:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (105, 1, 'CUSTOMER_ORDER', 'COMPLETED', 3, 'sess_hist_005',
'{"orderId":105,"sessionId":"sess_hist_005","openid":"o_zhao_vegan","partySize":1,"tableId":6,"tableNumber":"A06","waiterId":3,"status":"COMPLETED","totalAmount":54.00,"totalQuantity":3,"createTime":"2026-09-19 12:45:00","items":[{"dishId":57,"name":"清炒时蔬","dishName":"清炒时蔬","price":16.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":58,"name":"素食拼盘","dishName":"素食拼盘","price":28.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":47,"name":"柠檬薄荷水","dishName":"柠檬薄荷水","price":10.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-19 12:45:00');

-- [历史单 6] 一号服务 · 孙同学 · A02桌 · 黄焖鸡米饭(24) + 西瓜汁(15) = 39元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_006', 1, 2, 1, 'PAID', '2026-09-19 13:00:00', '2026-09-19 13:35:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_006', 'o_sun_value', '13811110006', '孙同学', 'OWNER_MEMBER', '2026-09-19 13:00:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (106, 'sess_hist_006', 1, 2, 7, '高性价比正餐米饭套餐', '25,116', 1, 25, 1, '2026-09-19 13:02:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (106, 7, 25, 1, 5, 'COMPLETED', '2026-09-19 13:05:00'),
       (106, 7, 116, 1, 5, 'COMPLETED', '2026-09-19 13:05:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (106, 1, 'CUSTOMER_ORDER', 'COMPLETED', 7, 'sess_hist_006',
'{"orderId":106,"sessionId":"sess_hist_006","openid":"o_sun_value","partySize":1,"tableId":2,"tableNumber":"A02","waiterId":7,"status":"COMPLETED","totalAmount":39.00,"totalQuantity":2,"createTime":"2026-09-19 13:05:00","items":[{"dishId":25,"name":"黄焖鸡米饭","dishName":"黄焖鸡米饭","price":24.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":116,"name":"西瓜汁","dishName":"西瓜汁","price":15.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-19 13:05:00');

-- [历史单 7] 阿强服务 · 陈小姐 · A01桌 · 虾饺皇(28) + 蜂蜜柚子茶(16) = 44元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_007', 1, 1, 1, 'PAID', '2026-09-19 15:30:00', '2026-09-19 16:15:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_007', 'o_chen_tea', '13811110007', '陈小姐', 'OWNER_MEMBER', '2026-09-19 15:30:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (107, 'sess_hist_007', 1, 1, 2, '下午茶精致点心饮品', '19,117', 1, 19, 1, '2026-09-19 15:32:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (107, 2, 19, 1, 5, 'COMPLETED', '2026-09-19 15:35:00'),
       (107, 2, 117, 1, 5, 'COMPLETED', '2026-09-19 15:35:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (107, 1, 'CUSTOMER_ORDER', 'COMPLETED', 2, 'sess_hist_007',
'{"orderId":107,"sessionId":"sess_hist_007","openid":"o_chen_tea","partySize":1,"tableId":1,"tableNumber":"A01","waiterId":2,"status":"COMPLETED","totalAmount":44.00,"totalQuantity":2,"createTime":"2026-09-19 15:35:00","items":[{"dishId":19,"name":"虾饺皇","dishName":"虾饺皇","price":28.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":117,"name":"蜂蜜柚子茶","dishName":"蜂蜜柚子茶","price":16.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-19 15:35:00');

-- [历史单 8] 小李服务 · 周先生 · A04桌 · 红烧排骨(35) + 蒜蓉西兰花(16) + 冬瓜排骨汤(28) = 79元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_008', 1, 4, 2, 'PAID', '2026-09-19 18:40:00', '2026-09-19 19:35:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_008', 'o_zhou_regular', '13811110008', '周先生', 'OWNER_MEMBER', '2026-09-19 18:40:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (108, 'sess_hist_008', 1, 4, 3, '家常滋补荤素汤品搭配', '11,67,136', 1, 11, 1, '2026-09-19 18:42:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (108, 3, 11, 1, 5, 'COMPLETED', '2026-09-19 18:45:00'),
       (108, 3, 67, 1, 5, 'COMPLETED', '2026-09-19 18:45:00'),
       (108, 3, 136, 1, 5, 'COMPLETED', '2026-09-19 18:45:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (108, 1, 'CUSTOMER_ORDER', 'COMPLETED', 3, 'sess_hist_008',
'{"orderId":108,"sessionId":"sess_hist_008","openid":"o_zhou_regular","partySize":2,"tableId":4,"tableNumber":"A04","waiterId":3,"status":"COMPLETED","totalAmount":79.00,"totalQuantity":3,"createTime":"2026-09-19 18:45:00","items":[{"dishId":11,"name":"红烧排骨","dishName":"红烧排骨","price":35.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":67,"name":"蒜蓉西兰花","dishName":"蒜蓉西兰花","price":16.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":136,"name":"冬瓜排骨汤","dishName":"冬瓜排骨汤","price":28.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-19 18:45:00');

-- [历史单 9] 一号服务 · 张健身 · A05桌 · 三文鱼牛油果沙拉(42) + 蛋白奶昔(22) = 64元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_009', 1, 5, 1, 'PAID', '2026-09-20 08:30:00', '2026-09-20 09:10:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_009', 'o_zhang_fitness', '13811110001', '张健身', 'OWNER_MEMBER', '2026-09-20 08:30:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (109, 'sess_hist_009', 1, 5, 7, '晨间运动后优质脂肪高蛋白轻食', '4,46', 1, 4, 1, '2026-09-20 08:32:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (109, 7, 4, 1, 5, 'COMPLETED', '2026-09-20 08:35:00'),
       (109, 7, 46, 1, 5, 'COMPLETED', '2026-09-20 08:35:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (109, 1, 'CUSTOMER_ORDER', 'COMPLETED', 7, 'sess_hist_009',
'{"orderId":109,"sessionId":"sess_hist_009","openid":"o_zhang_fitness","partySize":1,"tableId":5,"tableNumber":"A05","waiterId":7,"status":"COMPLETED","totalAmount":64.00,"totalQuantity":2,"createTime":"2026-09-20 08:35:00","items":[{"dishId":4,"name":"三文鱼牛油果沙拉","dishName":"三文鱼牛油果沙拉","price":42.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":46,"name":"蛋白奶昔","dishName":"蛋白奶昔","price":22.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-20 08:35:00');

-- [历史单 10] 阿强服务 · 王总 · V02包厢 · 麻辣香锅双人套餐(68) + 西瓜汁(15) = 83元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_010', 1, 8, 2, 'PAID', '2026-09-18 20:00:00', '2026-09-18 21:10:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_010', 'o_wang_business', '13811110002', '王总', 'OWNER_MEMBER', '2026-09-18 20:00:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (110, 'sess_hist_010', 1, 8, 2, '双人丰富套餐夜宵', '13,116', 1, 13, 1, '2026-09-18 20:02:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (110, 2, 13, 1, 5, 'COMPLETED', '2026-09-18 20:05:00'),
       (110, 2, 116, 1, 5, 'COMPLETED', '2026-09-18 20:05:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (110, 1, 'CUSTOMER_ORDER', 'COMPLETED', 2, 'sess_hist_010',
'{"orderId":110,"sessionId":"sess_hist_010","openid":"o_wang_business","partySize":2,"tableId":8,"tableNumber":"V02","waiterId":2,"status":"COMPLETED","totalAmount":83.00,"totalQuantity":2,"createTime":"2026-09-18 20:05:00","items":[{"dishId":13,"name":"麻辣香锅双人套餐","dishName":"麻辣香锅双人套餐","price":68.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":116,"name":"西瓜汁","dishName":"西瓜汁","price":15.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-18 20:05:00');

-- [历史单 11] 小李服务 · 刘同学 · A01桌 · 兰州拉面(20) + 冰美式(18) = 38元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_011', 1, 1, 1, 'PAID', '2026-09-20 09:30:00', '2026-09-20 10:00:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_011', 'o_liu_spicy', '13811110004', '刘同学', 'OWNER_MEMBER', '2026-09-20 09:30:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (111, 'sess_hist_011', 1, 1, 3, '快捷营养面食早午餐', '22,115', 1, 22, 1, '2026-09-20 09:32:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (111, 3, 22, 1, 5, 'COMPLETED', '2026-09-20 09:35:00'),
       (111, 3, 115, 1, 5, 'COMPLETED', '2026-09-20 09:35:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (111, 1, 'CUSTOMER_ORDER', 'COMPLETED', 3, 'sess_hist_011',
'{"orderId":111,"sessionId":"sess_hist_011","openid":"o_liu_spicy","partySize":1,"tableId":1,"tableNumber":"A01","waiterId":3,"status":"COMPLETED","totalAmount":38.00,"totalQuantity":2,"createTime":"2026-09-20 09:35:00","items":[{"dishId":22,"name":"兰州拉面","dishName":"兰州拉面","price":20.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":115,"name":"冰美式","dishName":"冰美式","price":18.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-20 09:35:00');

-- [历史单 12] 一号服务 · 赵先生 · A06桌 · 麻婆豆腐(18) + 西红柿鸡蛋面(18) = 36元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_012', 1, 6, 1, 'PAID', '2026-09-18 13:10:00', '2026-09-18 13:45:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_012', 'o_zhao_vegan', '13811110005', '赵先生', 'OWNER_MEMBER', '2026-09-18 13:10:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (112, 'sess_hist_012', 1, 6, 7, '清爽素食小份正餐', '59,21', 1, 59, 1, '2026-09-18 13:12:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (112, 7, 59, 1, 5, 'COMPLETED', '2026-09-18 13:15:00'),
       (112, 7, 21, 1, 5, 'COMPLETED', '2026-09-18 13:15:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (112, 1, 'CUSTOMER_ORDER', 'COMPLETED', 7, 'sess_hist_012',
'{"orderId":112,"sessionId":"sess_hist_012","openid":"o_zhao_vegan","partySize":1,"tableId":6,"tableNumber":"A06","waiterId":7,"status":"COMPLETED","totalAmount":36.00,"totalQuantity":2,"createTime":"2026-09-18 13:15:00","items":[{"dishId":59,"name":"麻婆豆腐","dishName":"麻婆豆腐","price":18.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":21,"name":"番茄鸡蛋面","dishName":"番茄鸡蛋面","price":18.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-18 13:15:00');

-- [历史单 13] 阿强服务 · 周先生 · A02桌 · 剁椒鱼头(52) + 回锅肉(28) + 白切鸡(38) = 118元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_013', 1, 2, 3, 'PAID', '2026-09-19 20:10:00', '2026-09-19 21:20:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_013', 'o_zhou_regular', '13811110008', '周先生', 'OWNER_MEMBER', '2026-09-19 20:10:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (113, 'sess_hist_013', 1, 2, 2, '朋友聚餐经典硬菜搭配', '17,65,18', 1, 17, 1, '2026-09-19 20:12:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (113, 2, 17, 1, 5, 'COMPLETED', '2026-09-19 20:15:00'),
       (113, 2, 65, 1, 5, 'COMPLETED', '2026-09-19 20:15:00'),
       (113, 2, 18, 1, 5, 'COMPLETED', '2026-09-19 20:15:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (113, 1, 'CUSTOMER_ORDER', 'COMPLETED', 2, 'sess_hist_013',
'{"orderId":113,"sessionId":"sess_hist_013","openid":"o_zhou_regular","partySize":3,"tableId":2,"tableNumber":"A02","waiterId":2,"status":"COMPLETED","totalAmount":118.00,"totalQuantity":3,"createTime":"2026-09-19 20:15:00","items":[{"dishId":17,"name":"剁椒鱼头","dishName":"剁椒鱼头","price":52.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":65,"name":"回锅肉","dishName":"回锅肉","price":28.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":18,"name":"白切鸡","dishName":"白切鸡","price":38.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-19 20:15:00');

-- [历史单 14] 小李服务 · 孙同学 · A03桌 · 咖喱鸡肉饭(25) + 鲜榨橙汁(15) = 40元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_014', 1, 3, 1, 'PAID', '2026-09-19 12:10:00', '2026-09-19 12:45:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_014', 'o_sun_value', '13811110006', '孙同学', 'OWNER_MEMBER', '2026-09-19 12:10:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (114, 'sess_hist_014', 1, 3, 3, '日式咖喱单人午餐套餐', '43,45', 1, 43, 1, '2026-09-19 12:12:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (114, 3, 43, 1, 5, 'COMPLETED', '2026-09-19 12:15:00'),
       (114, 3, 45, 1, 5, 'COMPLETED', '2026-09-19 12:15:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (114, 1, 'CUSTOMER_ORDER', 'COMPLETED', 3, 'sess_hist_014',
'{"orderId":114,"sessionId":"sess_hist_014","openid":"o_sun_value","partySize":1,"tableId":3,"tableNumber":"A03","waiterId":3,"status":"COMPLETED","totalAmount":40.00,"totalQuantity":2,"createTime":"2026-09-19 12:15:00","items":[{"dishId":43,"name":"咖喱鸡肉饭","dishName":"咖喱鸡肉饭","price":25.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":45,"name":"鲜榨橙汁","dishName":"鲜榨橙汁","price":15.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-19 12:15:00');

-- [历史单 15] 一号服务 · 陈小姐 · A04桌 · 虾仁蔬菜饭(30) + 西兰花鸡胸肉(25) + 柠檬薄荷水(10) = 65元
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_hist_015', 1, 4, 1, 'PAID', '2026-09-18 19:10:00', '2026-09-18 19:50:00');
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_hist_015', 'o_chen_tea', '13811110007', '陈小姐', 'OWNER_MEMBER', '2026-09-18 19:10:00');
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (115, 'sess_hist_015', 1, 4, 7, '健康清爽低脂晚餐组合', '2,5,47', 1, 2, 1, '2026-09-18 19:12:00');
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (115, 7, 2, 1, 5, 'COMPLETED', '2026-09-18 19:15:00'),
       (115, 7, 5, 1, 5, 'COMPLETED', '2026-09-18 19:15:00'),
       (115, 7, 47, 1, 5, 'COMPLETED', '2026-09-18 19:15:00');
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (115, 1, 'CUSTOMER_ORDER', 'COMPLETED', 7, 'sess_hist_015',
'{"orderId":115,"sessionId":"sess_hist_015","openid":"o_chen_tea","partySize":1,"tableId":4,"tableNumber":"A04","waiterId":7,"status":"COMPLETED","totalAmount":65.00,"totalQuantity":3,"createTime":"2026-09-18 19:15:00","items":[{"dishId":2,"name":"虾仁蔬菜饭","dishName":"虾仁蔬菜饭","price":30.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":5,"name":"西兰花鸡胸肉","dishName":"西兰花鸡胸肉","price":25.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":47,"name":"柠檬薄荷水","dishName":"柠檬薄荷水","price":10.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-18 19:15:00');

-- 6. 插入 2 笔典型异常清台案例（A04 桌顾客逃单 128 元 + A05 误占用测试释放 0 元）
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_abnormal_a04', 1, 4, 3, 'ABNORMAL_CLEARED', '2026-09-19 20:00:00', '2026-09-19 20:45:00'),
       ('sess_abnormal_a05', 1, 5, 2, 'ABNORMAL_CLEARED', '2026-09-20 09:00:00', '2026-09-20 09:15:00');

INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_abnormal_a04', 'o_liu_spicy', '13811110004', '刘同学', 'OWNER_MEMBER', '2026-09-19 20:00:00'),
       ('sess_abnormal_a05', 'o_sun_value', '13811110006', '孙同学', 'OWNER_MEMBER', '2026-09-20 09:00:00');

INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (116, 1, 'CUSTOMER_ORDER', 'CANCELLED', 2, 'sess_abnormal_a04',
'{"orderId":116,"sessionId":"sess_abnormal_a04","openid":"o_liu_spicy","partySize":3,"tableId":4,"tableNumber":"A04","waiterId":2,"status":"CANCELLED","totalAmount":128.00,"totalQuantity":3,"createTime":"2026-09-19 20:10:00","items":[{"dishId":13,"name":"麻辣香锅双人套餐","dishName":"麻辣香锅双人套餐","price":68.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":15,"name":"辣子鸡","dishName":"辣子鸡","price":38.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":22,"name":"兰州拉面","dishName":"兰州拉面","price":20.00,"quantity":1,"dishStatus":"SERVED"},{"dishId":116,"name":"西瓜汁","dishName":"西瓜汁","price":15.00,"quantity":1,"dishStatus":"SERVED"}]}',
'2026-09-19 20:10:00'),
(117, 1, 'CUSTOMER_ORDER', 'CANCELLED', 3, 'sess_abnormal_a05',
'{"orderId":117,"sessionId":"sess_abnormal_a05","openid":"o_sun_value","partySize":2,"tableId":5,"tableNumber":"A05","waiterId":3,"status":"CANCELLED","totalAmount":0.00,"totalQuantity":0,"createTime":"2026-09-20 09:05:00","items":[]}',
'2026-09-20 09:05:00');

INSERT INTO abnormal_table_clear_log (id, store_id, table_id, table_number, waiter_id, waiter_name, reason, remark, unpaid_amount, created_at)
VALUES (1, 1, 4, 'A04', 2, '服务员阿强', '顾客跑单/漏买单', '顾客同行人员趁高峰期分批离座未结账，已调取监控备查', 128.00, '2026-09-19 20:45:00'),
       (2, 1, 5, 'A05', 3, '服务员小李', '系统测试/误占用', '测试桌码绑定与开台联动流程，手动释放占用状态', 0.00, '2026-09-20 09:15:00');

-- 7. 插入 3 笔当前后厨实时进行中点单（动态 NOW() 计算，彻底消灭几千分钟旧数据！）
-- [实时单 1] A02 桌 · 下单 8 分钟前 · 待制作 (2份待开始) · 顾客刘同学 & 当前测试顾客 · 服务员小李
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_active_a02', 1, 2, 2, 'DINING', DATE_SUB(NOW(), INTERVAL 8 MINUTE), NOW());
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_active_a02', 'o_liu_spicy', '13811110004', '刘同学', 'OWNER_MEMBER', DATE_SUB(NOW(), INTERVAL 8 MINUTE)),
       ('sess_active_a02', 'o69x_11cz2TaGZXSJWe4zUkPEUpA', '15570917897', '微信顾客(当前测试)', 'MEMBER', DATE_SUB(NOW(), INTERVAL 8 MINUTE));
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (201, 'sess_active_a02', 1, 2, 3, '川香开胃两人就餐', '14,12', 1, 14, 1, DATE_SUB(NOW(), INTERVAL 8 MINUTE));
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (201, 3, 14, 1, NULL, 'CONFIRMED', DATE_SUB(NOW(), INTERVAL 8 MINUTE)),
       (201, 3, 12, 1, NULL, 'CONFIRMED', DATE_SUB(NOW(), INTERVAL 8 MINUTE));
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (201, 1, 'CUSTOMER_ORDER', 'PENDING', 3, 'sess_active_a02',
'{"orderId":201,"sessionId":"sess_active_a02","openid":"o_liu_spicy","partySize":2,"tableId":2,"tableNumber":"A02","waiterId":3,"status":"PENDING","totalAmount":68.00,"totalQuantity":2,"items":[{"dishId":14,"name":"水煮鱼","dishName":"水煮鱼","price":48.00,"quantity":1,"dishStatus":"PENDING"},{"dishId":12,"name":"鱼香肉丝","dishName":"鱼香肉丝","price":20.00,"quantity":1,"dishStatus":"PENDING"}]}',
DATE_SUB(NOW(), INTERVAL 8 MINUTE));

-- [实时单 2] A03 桌 · 下单 14 分钟前 · 正在烹饪 + 加急催单 · 顾客张健身 · 服务员阿强
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_active_a03', 1, 3, 2, 'DINING', DATE_SUB(NOW(), INTERVAL 14 MINUTE), NOW());
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_active_a03', 'o_zhang_fitness', '13811110001', '张健身', 'OWNER_MEMBER', DATE_SUB(NOW(), INTERVAL 14 MINUTE));
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (202, 'sess_active_a03', 1, 3, 2, '健身运动后高蛋白搭配', '1,5', 1, 1, 1, DATE_SUB(NOW(), INTERVAL 14 MINUTE));
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (202, 2, 1, 1, NULL, 'CONFIRMED', DATE_SUB(NOW(), INTERVAL 14 MINUTE)),
       (202, 2, 5, 1, NULL, 'CONFIRMED', DATE_SUB(NOW(), INTERVAL 14 MINUTE));
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (202, 1, 'CUSTOMER_ORDER', 'CONFIRMED', 2, 'sess_active_a03',
'{"orderId":202,"sessionId":"sess_active_a03","openid":"o_zhang_fitness","partySize":2,"tableId":3,"tableNumber":"A03","waiterId":2,"status":"CONFIRMED","totalAmount":53.00,"totalQuantity":2,"items":[{"dishId":1,"name":"鸡胸肉沙拉","dishName":"鸡胸肉沙拉","price":28.00,"quantity":1,"dishStatus":"COOKING"},{"dishId":5,"name":"西兰花鸡胸肉","dishName":"西兰花鸡胸肉","price":25.00,"quantity":1,"dishStatus":"PENDING"}]}',
DATE_SUB(NOW(), INTERVAL 14 MINUTE)),
(203, 1, 'ORDER_RUSH', 'PENDING', 2, 'sess_active_a03',
'{"orderId":202,"tableId":3,"tableNumber":"A03","waiterId":2,"reason":"顾客赶时间催出餐","rushTime":"NOW"}',
DATE_SUB(NOW(), INTERVAL 3 MINUTE));

-- [实时单 3] V01 包厢 · 下单 19 分钟前 · 1道出餐待传菜 + 1道烹饪中 · 顾客王总 · 服务员一号
INSERT INTO dining_session (id, store_id, table_id, party_size, status, create_time, update_time)
VALUES ('sess_active_v01', 1, 7, 2, 'DINING', DATE_SUB(NOW(), INTERVAL 19 MINUTE), NOW());
INSERT INTO dining_session_member (session_id, openid, phone, nick_name, role, create_time)
VALUES ('sess_active_v01', 'o_wang_business', '13811110002', '王总', 'OWNER_MEMBER', DATE_SUB(NOW(), INTERVAL 19 MINUTE));
INSERT INTO recommendation_record (id, session_id, store_id, table_id, waiter_id, query_text, recommended_dish_ids, adopted, adopted_dish_id, adopted_quantity, create_time)
VALUES (204, 'sess_active_v01', 1, 7, 7, '商务宴请精选荤菜', '11,10', 1, 11, 1, DATE_SUB(NOW(), INTERVAL 19 MINUTE));
INSERT INTO recommendation_feedback (record_id, waiter_id, adopted_dish_id, quantity, rating, status, create_time)
VALUES (204, 7, 11, 1, NULL, 'CONFIRMED', DATE_SUB(NOW(), INTERVAL 19 MINUTE)),
       (204, 7, 10, 1, NULL, 'CONFIRMED', DATE_SUB(NOW(), INTERVAL 19 MINUTE));
INSERT INTO waiter_notification_event (id, store_id, event_type, status, waiter_id, session_id, payload_json, create_time)
VALUES (204, 1, 'CUSTOMER_ORDER', 'CONFIRMED', 7, 'sess_active_v01',
'{"orderId":204,"sessionId":"sess_active_v01","openid":"o_wang_business","partySize":2,"tableId":7,"tableNumber":"V01","waiterId":7,"status":"CONFIRMED","totalAmount":57.00,"totalQuantity":2,"items":[{"dishId":11,"name":"红烧排骨","dishName":"红烧排骨","price":35.00,"quantity":1,"dishStatus":"READY"},{"dishId":10,"name":"宫保鸡丁","dishName":"宫保鸡丁","price":22.00,"quantity":1,"dishStatus":"COOKING"}]}',
DATE_SUB(NOW(), INTERVAL 19 MINUTE));

-- 8. 插入顾客风味真实评价与标签沉淀 (dish_review & dish_review_tag)
INSERT INTO dish_review (id, session_id, order_id, store_id, table_id, openid, dish_id, rating, overall_rating, service_rating, content, audit_status, feedback_type, create_time) VALUES
(1, 'sess_hist_001', 101, 1, 1, 'o_zhang_fitness', 1, 5, 5, 5, '鸡胸肉非常鲜嫩多汁，蔬菜新鲜爽口，沙拉汁清淡不油腻，减脂增肌期绝佳搭配！', 'APPROVED', 'CULINARY', '2026-09-18 13:10:00'),
(2, 'sess_hist_001', 101, 1, 1, 'o_zhang_fitness', 2, 5, 5, 5, '虾仁颗粒很大，蔬菜丰富，米饭粒粒分明，整体清淡爽口。', 'APPROVED', 'CULINARY', '2026-09-18 13:10:00'),
(3, 'sess_hist_002', 102, 1, 7, 'o_wang_business', 8, 5, 5, 5, '牛排火候刚好，黑椒汁浓郁醇厚，商务午餐非常体面！', 'APPROVED', 'CULINARY', '2026-09-18 19:45:00'),
(4, 'sess_hist_004', 104, 1, 5, 'o_liu_spicy', 14, 5, 5, 5, '水煮鱼太赞了！鱼肉滑嫩无刺，麻辣味纯正过瘾，豆芽打底很爽脆，必须五星好评！', 'APPROVED', 'CULINARY', '2026-09-19 19:20:00'),
(5, 'sess_hist_004', 104, 1, 5, 'o_liu_spicy', 9, 5, 5, 5, '番茄炒蛋酸甜浓郁，汤汁拌饭太绝了，非常有家常风味。', 'APPROVED', 'CULINARY', '2026-09-19 19:20:00'),
(6, 'sess_hist_005', 105, 1, 6, 'o_zhao_vegan', 57, 5, 5, 5, '时蔬清炒得很清爽，火候到位脆嫩鲜甜，少油少盐很健康。', 'APPROVED', 'CULINARY', '2026-09-19 13:25:00'),
(7, 'sess_hist_008', 108, 1, 4, 'o_zhou_regular', 11, 5, 5, 5, '排骨炖得软烂脱骨，酱香浓郁咸甜适口，老人和小孩都很喜欢吃。', 'APPROVED', 'CULINARY', '2026-09-19 19:40:00'),
(8, 'sess_hist_001', 101, 1, 1, 'o69x_11cz2TaGZXSJWe4zUkPEUpA', 1, 5, 5, 5, '沙拉非常新鲜，配合轻食酱口感层次很好，服务员上餐也很及时！', 'APPROVED', 'CULINARY', '2026-09-18 13:12:00');

INSERT INTO dish_review_tag (review_id, dish_id, tag_id, tag_name, category, polarity, confidence, snippet, create_time) VALUES
(1, 1, 10, '鲜嫩多汁', 'TEXTURE', 1, 0.980, '鸡胸肉非常鲜嫩多汁', '2026-09-18 13:10:00'),
(1, 1, 2, '清淡', 'FLAVOR', 1, 0.960, '沙拉汁清淡不油腻', '2026-09-18 13:10:00'),
(1, 1, 11, '爽脆可口', 'TEXTURE', 1, 0.950, '蔬菜新鲜爽口', '2026-09-18 13:10:00'),
(2, 2, 2, '清淡', 'FLAVOR', 1, 0.950, '整体清淡爽口', '2026-09-18 13:10:00'),
(3, 8, 4, '浓郁', 'FLAVOR', 1, 0.970, '黑椒汁浓郁醇厚', '2026-09-18 19:45:00'),
(4, 14, 16, '麻辣过瘾', 'SPICE', 1, 0.990, '麻辣味纯正过瘾', '2026-09-19 19:20:00'),
(4, 14, 10, '鲜嫩多汁', 'TEXTURE', 1, 0.970, '鱼肉滑嫩无刺', '2026-09-19 19:20:00'),
(5, 9, 1, '酸甜可口', 'FLAVOR', 1, 0.980, '番茄炒蛋酸甜浓郁', '2026-09-19 19:20:00'),
(6, 57, 11, '爽脆可口', 'TEXTURE', 1, 0.960, '脆嫩鲜甜', '2026-09-19 13:25:00'),
(7, 11, 12, '软糯', 'TEXTURE', 1, 0.980, '排骨炖得软烂脱骨', '2026-09-19 19:40:00'),
(8, 1, 11, '爽脆可口', 'TEXTURE', 1, 0.960, '沙拉非常新鲜', '2026-09-18 13:12:00');

-- 9. 菜品动态标签自进化画像沉淀 (dish_tag_evolution)
INSERT INTO dish_tag_evolution (dish_id, tag_id, tag_name, category, polarity, raw_count, positive_count, negative_count, recent_7d_count, decayed_weight, confidence_score, last_review_time, create_time, update_time) VALUES
(1, 10, '鲜嫩多汁', 'TEXTURE', 1, 12, 12, 0, 12, 0.9250, 0.980, '2026-09-18 13:10:00', NOW(), NOW()),
(1, 2, '清淡', 'FLAVOR', 1, 15, 14, 1, 15, 0.8860, 0.960, '2026-09-18 13:10:00', NOW(), NOW()),
(1, 11, '爽脆可口', 'TEXTURE', 1, 10, 10, 0, 10, 0.8120, 0.950, '2026-09-18 13:10:00', NOW(), NOW()),
(14, 16, '麻辣过瘾', 'SPICE', 1, 18, 18, 0, 18, 0.9480, 0.990, '2026-09-19 19:20:00', NOW(), NOW()),
(14, 10, '鲜嫩多汁', 'TEXTURE', 1, 16, 15, 1, 16, 0.9100, 0.970, '2026-09-19 19:20:00', NOW(), NOW()),
(9, 1, '酸甜可口', 'FLAVOR', 1, 22, 21, 1, 22, 0.9350, 0.980, '2026-09-19 19:20:00', NOW(), NOW()),
(8, 4, '浓郁', 'FLAVOR', 1, 14, 14, 0, 14, 0.8920, 0.970, '2026-09-18 19:45:00', NOW(), NOW()),
(11, 12, '软糯', 'TEXTURE', 1, 16, 16, 0, 16, 0.9150, 0.980, '2026-09-19 19:40:00', NOW(), NOW());
