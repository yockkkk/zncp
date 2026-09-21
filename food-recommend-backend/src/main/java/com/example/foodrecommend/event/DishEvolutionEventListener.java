package com.example.foodrecommend.event;

import com.example.foodrecommend.service.DishEvolutionEngine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 菜品风味动态演化事件监听器
 * 运行在 dishEvolutionExecutor 专属有界线程池中，非阻塞解耦评价处理。
 *
 * <p>CON-1：仅在评价写库事务提交成功后才触发（AFTER_COMMIT），消除
 * "读到未提交数据 / 事务回滚后标签仍进化" 的发布/提交竞态。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DishEvolutionEventListener {

    private final DishEvolutionEngine dishEvolutionEngine;

    @Async("dishEvolutionExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReviewSubmitted(ReviewSubmittedEvent event) {
        if (event == null || event.getItems() == null || event.getItems().isEmpty()) {
            log.warn("Received empty ReviewSubmittedEvent, ignoring.");
            return;
        }

        String threadName = Thread.currentThread().getName();
        log.info("[DishEvolutionEventListener] Processing batchId={}, itemsCount={} on thread={}",
                event.getBatchId(), event.getItems().size(), threadName);

        long startTime = System.currentTimeMillis();
        try {
            // 调用多智能体处理引擎（A1过滤 -> A2标签归一 -> A3时间衰减演化 -> A4异常预警）
            dishEvolutionEngine.processReviewBatch(event);
            long cost = System.currentTimeMillis() - startTime;
            log.info("[DishEvolutionEventListener] Batch {} processed successfully in {} ms",
                    event.getBatchId(), cost);
        } catch (Exception e) {
            log.error("[DishEvolutionEventListener] Error processing review batchId={}: {}",
                    event.getBatchId(), e.getMessage(), e);
            // 异常被捕获并记录日志，避免线程池工作线程崩溃
        }
    }
}
