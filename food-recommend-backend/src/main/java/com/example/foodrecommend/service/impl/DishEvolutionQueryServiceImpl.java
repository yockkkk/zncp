package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.DishAnomalyVO;
import com.example.foodrecommend.dto.DishEvolutionVO;
import com.example.foodrecommend.entity.DishAnomalyLog;
import com.example.foodrecommend.mapper.DishAnomalyLogMapper;
import com.example.foodrecommend.service.DishEvolutionEngine;
import com.example.foodrecommend.service.DishEvolutionQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class DishEvolutionQueryServiceImpl implements DishEvolutionQueryService {

    private final DishEvolutionEngine dishEvolutionEngine;
    private final DishAnomalyLogMapper dishAnomalyLogMapper;

    @Override
    @Transactional(readOnly = true)
    public DishEvolutionVO getDishEvolution(Long dishId) {
        DishEvolutionVO vo = dishEvolutionEngine.getDishEvolution(dishId);
        if (vo == null) {
            throw new BusinessException("菜品不存在: ID=" + dishId);
        }
        return vo;
    }

    @Override
    @Transactional(readOnly = true)
    public List<DishAnomalyVO> listAnomalies(Long storeId, Long dishId, Boolean resolved, String severity) {
        LambdaQueryWrapper<DishAnomalyLog> wrapper = new LambdaQueryWrapper<DishAnomalyLog>()
                .orderByDesc(DishAnomalyLog::getCreateTime);

        if (storeId != null) {
            wrapper.eq(DishAnomalyLog::getStoreId, storeId);
        }
        if (dishId != null) {
            wrapper.eq(DishAnomalyLog::getDishId, dishId);
        }
        if (resolved != null) {
            wrapper.eq(DishAnomalyLog::getStatus, resolved ? "RESOLVED" : "UNRESOLVED");
        } else {
            wrapper.eq(DishAnomalyLog::getStatus, "UNRESOLVED");
        }
        if (severity != null && !severity.isBlank()) {
            wrapper.eq(DishAnomalyLog::getSeverity, severity.trim().toUpperCase());
        }

        List<DishAnomalyLog> logs = dishAnomalyLogMapper.selectList(wrapper);
        if (logs == null || logs.isEmpty()) {
            return Collections.emptyList();
        }

        List<DishAnomalyVO> result = new ArrayList<>();
        for (DishAnomalyLog al : logs) {
            result.add(DishAnomalyVO.builder()
                    .id(al.getId())
                    .storeId(al.getStoreId())
                    .dishId(al.getDishId())
                    .dishName(al.getDishName())
                    .anomalyType(al.getAnomalyType())
                    .severity(al.getSeverity())
                    .metricName(al.getMetricName())
                    .metricValue(al.getMetricValue() != null ? al.getMetricValue().doubleValue() : 0.0)
                    .thresholdValue(al.getThresholdValue() != null ? al.getThresholdValue().doubleValue() : 0.0)
                    .triggerReason(al.getTriggerReason())
                    .chefRecommendation(al.getChefRecommendation())
                    .status(al.getStatus())
                    .resolvedBy(al.getResolvedBy())
                    .resolutionNote(al.getResolutionNote())
                    .createTime(al.getCreateTime())
                    .resolveTime(al.getResolveTime())
                    .build());
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void resolveAnomaly(Long anomalyId, String resolutionNotes) {
        DishAnomalyLog logItem = dishAnomalyLogMapper.selectById(anomalyId);
        if (logItem == null) {
            throw new BusinessException("异常记录不存在: ID=" + anomalyId);
        }
        logItem.setStatus("RESOLVED");
        logItem.setResolveTime(LocalDateTime.now());
        if (resolutionNotes != null && !resolutionNotes.isBlank()) {
            logItem.setResolutionNote(resolutionNotes.trim());
        }
        dishAnomalyLogMapper.updateById(logItem);
        log.info("[DishEvolutionQueryService] Resolved anomaly id={}", anomalyId);
    }
}
