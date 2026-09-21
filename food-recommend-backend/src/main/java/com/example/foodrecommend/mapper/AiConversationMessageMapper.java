package com.example.foodrecommend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.foodrecommend.entity.AiConversationMessage;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AiConversationMessageMapper extends BaseMapper<AiConversationMessage> {
}