package com.xiaokai.kimopic.model.dto.analyze;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "空间排名分析请求参数")
@Data
public class SpaceRankAnalyzeRequest implements Serializable {

    /**
     * 排名前 N 的空间
     */
    @Schema(description = "排名前 N 的空间")
    private Integer topN = 10;

    private static final long serialVersionUID = 1L;
}

