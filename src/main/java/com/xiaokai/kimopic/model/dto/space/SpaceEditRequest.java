package com.xiaokai.kimopic.model.dto.space;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "空间编辑请求参数")
@Data
public class SpaceEditRequest implements Serializable {

    /**
     * 空间 id
     */
    @Schema(description = "空间 id" ,requiredMode = Schema.RequiredMode.REQUIRED)
    private Long id;

    /**
     * 空间名称
     */
    @Schema(description = "空间名称")
    private String spaceName;

    private static final long serialVersionUID = 1L;
}

