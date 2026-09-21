package com.example.foodrecommend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.foodrecommend.entity.CopilotPendingAction;
import org.apache.ibatis.annotations.Mapper;

/**
 * Copilot 待确认动作 Mapper。
 */
@Mapper
public interface CopilotPendingActionMapper extends BaseMapper<CopilotPendingAction> {
}
