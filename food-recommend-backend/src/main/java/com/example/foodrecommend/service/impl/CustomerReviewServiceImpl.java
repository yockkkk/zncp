package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerOrderReviewDetailDTO;
import com.example.foodrecommend.dto.CustomerReviewSubmitRequest;
import com.example.foodrecommend.dto.CustomerReviewSubmitResponse;
import com.example.foodrecommend.dto.DishReviewItemDTO;
import com.example.foodrecommend.dto.DishReviewTagDTO;
import com.example.foodrecommend.dto.WaiterRecommendationEventDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.DishReview;
import com.example.foodrecommend.entity.DishReviewTag;
import com.example.foodrecommend.entity.DishTag;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.entity.WaiterNotificationEvent;
import com.example.foodrecommend.event.ReviewSubmittedEvent;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.mapper.DishReviewTagMapper;
import com.example.foodrecommend.mapper.DishTagMapper;
import com.example.foodrecommend.mapper.StoreTableMapper;
import com.example.foodrecommend.mapper.WaiterNotificationEventMapper;
import com.example.foodrecommend.service.CustomerReviewService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerReviewServiceImpl implements CustomerReviewService {

    private final DishReviewMapper dishReviewMapper;
    private final DishMapper dishMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired(required = false)
    private DishReviewTagMapper dishReviewTagMapper;

    @Autowired(required = false)
    private DishTagMapper dishTagMapper;

    @Autowired(required = false)
    private WaiterNotificationEventMapper waiterNotificationEventMapper;

    @Autowired(required = false)
    private StoreTableMapper storeTableMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final Set<String> KNOWN_NEGATIVE_TAGS = Set.of(
            "偏咸", "偏油", "份量偏少", "温度不够/温吞", "肉质发柴", "调味欠佳", "口感柴老",
            "偏淡", "偏甜", "偏酸", "油腻发闷", "夹生不熟", "过辣难咽", "辣味不足",
            "菜品放凉", "火候过大", "欠火候", "食材不新鲜", "鱼肉发腥", "难吃", "味道怪"
    );

    private static final Set<String> KNOWN_POSITIVE_TAGS = Set.of(
            "鲜嫩多汁", "份量十足", "热气腾腾", "咸淡适中", "麻辣过瘾", "香浓郁",
            "酸甜适中", "肉质鲜嫩", "酥脆爽口", "清爽不腻", "软糯可口", "劲道有嚼劲",
            "辣度适中", "份量充足", "温热适口", "食材新鲜"
    );

    /**
     * 智能校准评分：若顾客勾选了负向差评标签，评分绝不可出现 4~5 星假好评
     */
    private Integer sanitizeRatingWithTags(Integer originalRating, List<DishReviewTagDTO> tags) {
        if (tags == null || tags.isEmpty()) {
            return (originalRating != null && originalRating >= 1) ? Math.min(5, originalRating) : 5;
        }
        int negCount = 0;
        int posCount = 0;
        for (DishReviewTagDTO t : tags) {
            if (t == null) continue;
            Integer pol = t.getPolarity();
            String name = t.getTagName() != null ? t.getTagName().trim() : "";
            boolean isNeg = (pol != null && pol < 0) || KNOWN_NEGATIVE_TAGS.contains(name);
            boolean isPos = (pol != null && pol > 0) || KNOWN_POSITIVE_TAGS.contains(name);
            if (isNeg) {
                negCount++;
            } else if (isPos) {
                posCount++;
            }
        }
        if (negCount > 0) {
            // 存在负向差评标签时，评分绝不可高于 3 星
            if (negCount >= 2) {
                return 1; // 2个及以上差评标签 -> 1星 (非常不满意)
            } else if (posCount >= 1) {
                return (originalRating != null && originalRating <= 3 && originalRating >= 1) ? originalRating : 3; // 褒贬折中 -> 3星
            } else {
                return (originalRating != null && originalRating <= 2 && originalRating >= 1) ? originalRating : 2; // 单一差评标签 -> 2星
            }
        }
        if (originalRating == null || originalRating < 1) {
            return posCount > 0 ? 5 : 5;
        }
        return Math.min(5, Math.max(1, originalRating));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CustomerReviewSubmitResponse submitReviews(CustomerReviewSubmitRequest request) {
        if (request.getReviews() == null || request.getReviews().isEmpty()) {
            throw new BusinessException("评价列表不能为空");
        }

        // 幂等防护：若传入 orderId，检查该订单是否已提交过评价，防止重复提交
        if (request.getOrderId() != null && dishReviewMapper != null) {
            Long existingCount = dishReviewMapper.selectCount(
                    new LambdaQueryWrapper<DishReview>().eq(DishReview::getOrderId, request.getOrderId()));
            if (existingCount != null && existingCount > 0) {
                throw new BusinessException("该订单已提交过评价，无需重复提交");
            }
        }

        String batchId = "batch_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8);
        LocalDateTime now = LocalDateTime.now();

        // 自动解析 tableId
        Long resolvedTableId = request.getTableId();
        if (resolvedTableId == null && request.getOrderId() != null && waiterNotificationEventMapper != null) {
            try {
                WaiterNotificationEvent orderEvent = waiterNotificationEventMapper.selectById(request.getOrderId());
                if (orderEvent != null && orderEvent.getPayloadJson() != null) {
                    WaiterRecommendationEventDTO payload = objectMapper.readValue(
                            orderEvent.getPayloadJson(), WaiterRecommendationEventDTO.class);
                    resolvedTableId = payload.getTableId();
                }
            } catch (Exception ignored) {}
        }

        Integer overallRating = request.getOverallRating() != null ? request.getOverallRating() : 5;
        Integer serviceRating = request.getServiceRating() != null ? request.getServiceRating() : 5;

        List<Long> generatedIds = new ArrayList<>();
        List<ReviewSubmittedEvent.ReviewItemEventPayload> eventPayloads = new ArrayList<>();

        for (DishReviewItemDTO item : request.getReviews()) {
            // 校验菜品是否存在
            Dish dish = dishMapper.selectById(item.getDishId());
            if (dish == null) {
                throw new BusinessException("评价的菜品不存在: ID=" + item.getDishId());
            }

            String contentStr = item.getContent();
            if (contentStr == null || contentStr.isBlank()) {
                if (item.getTags() != null && !item.getTags().isEmpty()) {
                    contentStr = item.getTags().stream()
                            .map(DishReviewTagDTO::getTagName)
                            .filter(s -> s != null && !s.isBlank())
                            .collect(Collectors.joining("，"));
                }
                if (contentStr == null || contentStr.isBlank()) {
                    contentStr = "顾客就餐好评";
                }
            }

            // 防御性校准：根据顾客勾选的标签智能校验评分，杜绝“差评标签配5星高分”数据不一致
            Integer finalRating = sanitizeRatingWithTags(item.getRating(), item.getTags());

            // 同步持久化原始评价记录（状态 PENDING）
            DishReview review = new DishReview();
            review.setSessionId(request.getSessionId());
            review.setOrderId(request.getOrderId());
            review.setStoreId(request.getStoreId());
            review.setTableId(resolvedTableId);
            review.setOpenid(request.getOpenid());
            review.setDishId(item.getDishId());
            review.setRating(finalRating);
            review.setOverallRating(overallRating);
            review.setServiceRating(serviceRating);
            review.setContent(contentStr);
            review.setAuditStatus("PENDING");
            review.setFeedbackType("CULINARY");
            review.setCreateTime(now);
            review.setUpdateTime(now);

            dishReviewMapper.insert(review);
            generatedIds.add(review.getId());

            // 若顾客勾选了标签，同步持久化到 dish_review_tag（防单品内重复勾选）
            if (item.getTags() != null && !item.getTags().isEmpty() && dishReviewTagMapper != null) {
                Set<String> seenItemTagNames = new HashSet<>();
                for (DishReviewTagDTO tagDTO : item.getTags()) {
                    if (tagDTO == null || tagDTO.getTagName() == null || tagDTO.getTagName().isBlank()) {
                        continue;
                    }
                    String tagName = tagDTO.getTagName().trim();
                    if (!seenItemTagNames.add(tagName)) {
                        continue;
                    }
                    Long tagId = tagDTO.getTagId();
                    String category = tagDTO.getCategory();
                    Integer polarity = tagDTO.getPolarity() != null ? tagDTO.getPolarity() : 1;

                    if ((tagId == null || category == null) && dishTagMapper != null) {
                        try {
                            DishTag dt = dishTagMapper.selectOne(new LambdaQueryWrapper<DishTag>()
                                    .eq(DishTag::getTagName, tagName).last("LIMIT 1"));
                            if (dt != null) {
                                if (tagId == null) tagId = dt.getId();
                                if (category == null) category = dt.getCategory();
                                if (tagDTO.getPolarity() == null) polarity = dt.getPolarity();
                            }
                        } catch (Exception ignored) {}
                    }
                    if (tagId == null) tagId = 0L;
                    if (category == null) category = "FLAVOR";

                    DishReviewTag drt = DishReviewTag.builder()
                            .reviewId(review.getId())
                            .dishId(item.getDishId())
                            .tagId(tagId)
                            .tagName(tagName)
                            .category(category)
                            .polarity(polarity)
                            .confidence(new BigDecimal("1.000"))
                            .snippet("顾客评价勾选")
                            .createTime(now)
                            .build();
                    dishReviewTagMapper.insert(drt);
                }
            }

            eventPayloads.add(ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                    .reviewId(review.getId())
                    .dishId(item.getDishId())
                    .rating(finalRating)
                    .content(contentStr)
                    .tags(item.getTags())
                    .build());
        }

        // 构造并分发 Spring 异步事件
        ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                .batchId(batchId)
                .orderId(request.getOrderId())
                .sessionId(request.getSessionId())
                .storeId(request.getStoreId())
                .tableId(resolvedTableId)
                .openid(request.getOpenid())
                .overallRating(overallRating)
                .serviceRating(serviceRating)
                .submittedAt(now)
                .items(eventPayloads)
                .build();

        eventPublisher.publishEvent(event);
        log.info("[CustomerReviewService] Published ReviewSubmittedEvent batchId={}, orderId={}, reviewCount={}",
                batchId, request.getOrderId(), eventPayloads.size());

        return CustomerReviewSubmitResponse.builder()
                .status("QUEUED")
                .batchId(batchId)
                .reviewCount(eventPayloads.size())
                .reviewIds(generatedIds)
                .submittedAt(now)
                .message("评价已收到，AI风味画像正在计算更新中")
                .build();
    }

    @Override
    public CustomerOrderReviewDetailDTO getOrderReviewDetail(Long orderId, String sessionId, String openid) {
        if (orderId == null && (sessionId == null || sessionId.isBlank())) {
            throw new BusinessException("orderId 或 sessionId 必须提供至少一个");
        }
        // SEC-2：评价查询必须按可信身份过滤（openid 由控制器以令牌写入），防止枚举 orderId 读他人评价
        if (openid == null || openid.isBlank()) {
            throw new BusinessException("缺少顾客身份标识，请先登录后再查询评价");
        }

        LambdaQueryWrapper<DishReview> qw = new LambdaQueryWrapper<>();
        if (orderId != null) {
            qw.eq(DishReview::getOrderId, orderId);
        } else {
            qw.eq(DishReview::getSessionId, sessionId);
        }
        qw.eq(DishReview::getOpenid, openid.trim());
        qw.orderByAsc(DishReview::getId);

        List<DishReview> reviews = dishReviewMapper.selectList(qw);

        if (reviews == null || reviews.isEmpty()) {
            // 未评价状态：尝试从 orderId 补全元数据
            String tableNumber = "";
            String sid = sessionId;
            Long storeId = 1L;
            if (orderId != null && waiterNotificationEventMapper != null) {
                try {
                    WaiterNotificationEvent ev = waiterNotificationEventMapper.selectById(orderId);
                    if (ev != null) {
                        storeId = ev.getStoreId();
                        sid = ev.getSessionId();
                        if (ev.getPayloadJson() != null) {
                            WaiterRecommendationEventDTO payload = objectMapper.readValue(
                                    ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                            tableNumber = payload.getTableNumber();
                        }
                    }
                } catch (Exception ignored) {}
            }

            return CustomerOrderReviewDetailDTO.notReviewed(orderId, sid, storeId, tableNumber, openid);
        }

        DishReview first = reviews.get(0);
        String createTimeStr = first.getCreateTime() != null ? first.getCreateTime().format(TIME_FORMATTER) : "";

        // 桌号获取
        String tableNumber = "";
        if (first.getTableId() != null && storeTableMapper != null) {
            try {
                StoreTable table = storeTableMapper.selectById(first.getTableId());
                if (table != null) tableNumber = table.getTableNumber();
            } catch (Exception ignored) {}
        }
        if ((tableNumber == null || tableNumber.isBlank()) && first.getOrderId() != null && waiterNotificationEventMapper != null) {
            try {
                WaiterNotificationEvent ev = waiterNotificationEventMapper.selectById(first.getOrderId());
                if (ev != null && ev.getPayloadJson() != null) {
                    WaiterRecommendationEventDTO payload = objectMapper.readValue(
                            ev.getPayloadJson(), WaiterRecommendationEventDTO.class);
                    tableNumber = payload.getTableNumber();
                }
            } catch (Exception ignored) {}
        }

        List<CustomerOrderReviewDetailDTO.CustomerDishReviewDetailItemDTO> dishReviewItems = new ArrayList<>();
        for (DishReview r : reviews) {
            Dish dish = dishMapper.selectById(r.getDishId());
            String dishName = dish != null ? dish.getName() : "菜品#" + r.getDishId();
            String dishImage = dish != null ? dish.getImageUrl() : "";

            List<DishReviewTagDTO> tagDTOs = new ArrayList<>();
            if (dishReviewTagMapper != null) {
                try {
                    List<DishReviewTag> dbTags = dishReviewTagMapper.selectByReviewId(r.getId());
                    if (dbTags != null) {
                        Set<String> seenTagNames = new LinkedHashSet<>();
                        for (DishReviewTag dt : dbTags) {
                            if (dt != null && dt.getTagName() != null && !dt.getTagName().isBlank()) {
                                String cleanTagName = dt.getTagName().trim();
                                if (seenTagNames.add(cleanTagName)) {
                                    tagDTOs.add(DishReviewTagDTO.builder()
                                            .tagId(dt.getTagId())
                                            .tagName(cleanTagName)
                                            .category(dt.getCategory())
                                            .polarity(dt.getPolarity())
                                            .build());
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }

            dishReviewItems.add(CustomerOrderReviewDetailDTO.CustomerDishReviewDetailItemDTO.builder()
                    .reviewId(r.getId())
                    .dishId(r.getDishId())
                    .dishName(dishName)
                    .dishImageUrl(dishImage)
                    .rating(r.getRating())
                    .content(r.getContent())
                    .comment(r.getContent())
                    .tags(tagDTOs)
                    .build());
        }

        return CustomerOrderReviewDetailDTO.builder()
                .reviewed(true)
                .hasReviewed(true)
                .orderId(first.getOrderId() != null ? first.getOrderId() : orderId)
                .sessionId(first.getSessionId())
                .storeId(first.getStoreId())
                .tableNumber(tableNumber)
                .openid(first.getOpenid() != null ? first.getOpenid() : openid)
                .overallRating(first.getOverallRating() != null ? first.getOverallRating() : first.getRating())
                .serviceRating(first.getServiceRating() != null ? first.getServiceRating() : 5)
                .createTime(createTimeStr)
                .dishReviews(dishReviewItems)
                .build();
    }
}
