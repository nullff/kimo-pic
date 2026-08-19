package com.xiaokai.kimopic.model.vo.analyze;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "空间用户上传行为分析响应参数")
public class SpaceUserAnalyzeResponse implements Serializable {

    /**
     * 时间区间
     */
    @Schema(description = "时间区间")
    private String period;

    /**
     * 上传数量
     */
    @Schema(description = "上传数量")
    private Long count;

    private static final long serialVersionUID = 1L;
}

