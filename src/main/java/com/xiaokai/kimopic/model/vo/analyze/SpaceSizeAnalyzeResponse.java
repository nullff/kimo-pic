package com.xiaokai.kimopic.model.vo.analyze;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "空间大小分析响应参数")

public class SpaceSizeAnalyzeResponse implements Serializable {

    /**
     * 图片大小范围
     */
    @Schema(description = "图片大小范围")
    private String sizeRange;

    /**
     * 图片数量
     */
    @Schema(description = "图片数量")
    private Long count;

    private static final long serialVersionUID = 1L;
}

