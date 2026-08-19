package com.xiaokai.kimopic.model.dto.analyze;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "空间分析请求参数")
@Data
public class SpaceAnalyzeRequest implements Serializable {

    /**
     * 空间 ID
     */
    @Schema(description = "空间 ID（仅在queryPublic和queryAll都为false时生效）")
    private Long spaceId;

    /**
     * 是否查询公共图库
     */
    @Schema(description = "是否分析公共图库")
    private boolean queryPublic;

    /**
     * 全空间分析
     */
    @Schema(description = "是否全空间分析")
    private boolean queryAll;

    private static final long serialVersionUID = 1L;
}

