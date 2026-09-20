package com.example.foodrecommend.dto.copilot;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 * 顾客点单条目（copilot 包兼容别名）
 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class CustomerOrderItemDTO extends com.example.foodrecommend.dto.CustomerOrderItemDTO {
}
