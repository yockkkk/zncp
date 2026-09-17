package com.example.foodrecommend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "顾客评价提交响应VO")
public class CustomerReviewSubmitResponse implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "处理状态: QUEUED", example = "QUEUED")
    private String status;

    @Schema(description = "评价批次号", example = "rev_batch_1726557600000_101")
    private String batchId;

    @Schema(description = "接收评价条数", example = "2")
    private Integer reviewCount;

    @Schema(description = "生成的持久化评价记录ID列表", example = "[1001, 1002]")
    private List<Long> reviewIds;

    @Schema(description = "提交时间")
    private LocalDateTime submittedAt;

    @Schema(description = "友好提示信息", example = "评价已收到，AI风味画像正在更新中")
    private String message;
}
