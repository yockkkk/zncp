package com.example.foodrecommend.service.impl;

import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.CustomerReviewSubmitRequest;
import com.example.foodrecommend.dto.CustomerReviewSubmitResponse;
import com.example.foodrecommend.dto.DishReviewItemDTO;
import com.example.foodrecommend.entity.Dish;
import com.example.foodrecommend.entity.DishReview;
import com.example.foodrecommend.event.ReviewSubmittedEvent;
import com.example.foodrecommend.mapper.DishMapper;
import com.example.foodrecommend.mapper.DishReviewMapper;
import com.example.foodrecommend.service.CustomerReviewService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerReviewServiceImpl implements CustomerReviewService {

    private final DishReviewMapper dishReviewMapper;
    private final DishMapper dishMapper;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CustomerReviewSubmitResponse submitReviews(CustomerReviewSubmitRequest request) {
        if (request.getReviews() == null || request.getReviews().isEmpty()) {
            throw new BusinessException("评价列表不能为空");
        }

        String batchId = "batch_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8);
        LocalDateTime now = LocalDateTime.now();

        List<Long> generatedIds = new ArrayList<>();
        List<ReviewSubmittedEvent.ReviewItemEventPayload> eventPayloads = new ArrayList<>();

        for (DishReviewItemDTO item : request.getReviews()) {
            // 校验菜品是否存在
            Dish dish = dishMapper.selectById(item.getDishId());
            if (dish == null) {
                throw new BusinessException("评价的菜品不存在: ID=" + item.getDishId());
            }

            // 同步持久化原始评价记录（状态 PENDING）
            DishReview review = new DishReview();
            review.setSessionId(request.getSessionId());
            review.setStoreId(request.getStoreId());
            review.setTableId(request.getTableId());
            review.setOpenid(request.getOpenid());
            review.setDishId(item.getDishId());
            review.setRating(item.getRating());
            review.setContent(item.getContent());
            review.setAuditStatus("PENDING");
            review.setFeedbackType("CULINARY");
            review.setCreateTime(now);
            review.setUpdateTime(now);

            dishReviewMapper.insert(review);
            generatedIds.add(review.getId());

            eventPayloads.add(ReviewSubmittedEvent.ReviewItemEventPayload.builder()
                    .reviewId(review.getId())
                    .dishId(item.getDishId())
                    .rating(item.getRating())
                    .content(item.getContent())
                    .build());
        }

        // 构造并分发 Spring 异步事件
        ReviewSubmittedEvent event = ReviewSubmittedEvent.builder()
                .batchId(batchId)
                .sessionId(request.getSessionId())
                .storeId(request.getStoreId())
                .tableId(request.getTableId())
                .openid(request.getOpenid())
                .submittedAt(now)
                .items(eventPayloads)
                .build();

        eventPublisher.publishEvent(event);
        log.info("[CustomerReviewService] Published ReviewSubmittedEvent batchId={}, reviewCount={}",
                batchId, eventPayloads.size());

        return CustomerReviewSubmitResponse.builder()
                .status("QUEUED")
                .batchId(batchId)
                .reviewCount(eventPayloads.size())
                .reviewIds(generatedIds)
                .submittedAt(now)
                .message("评价已收到，AI风味画像正在计算更新中")
                .build();
    }
}
