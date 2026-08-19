package com.xiaokai.kimopic.model.dto.analyze;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "空间用户上传行为分析请求参数")
public class SpaceUserAnalyzeRequest extends SpaceAnalyzeRequest {

    /**
     * 用户 ID
     */
    @Schema(description = "用户 ID")
    private Long userId;

    /**
     * 时间维度：day / week / month
     */
    @Schema(description = "时间维度：day / week / month")
    private String timeDimension;
}

