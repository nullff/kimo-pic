package com.xiaokai.kimopic.common;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "删除请求")
@Data
public class DeleteRequest implements Serializable {

    /**
     * id
     */
    @Schema(description = "要删除的数据 id", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long id;

    private static final long serialVersionUID = 1L;
}

