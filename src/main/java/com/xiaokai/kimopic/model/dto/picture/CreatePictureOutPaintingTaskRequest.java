package com.xiaokai.kimopic.model.dto.picture;

import com.xiaokai.kimopic.api.aliyunai.model.CreateOutPaintingTaskRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Data
public class CreatePictureOutPaintingTaskRequest implements Serializable {

    /**
     * 图片 id
     */
    @Schema(description = "图片 id")
    private Long pictureId;

    /**
     * 扩图参数
     */
    @Schema(description = "扩图参数")
    private CreateOutPaintingTaskRequest.Parameters parameters;

    private static final long serialVersionUID = 1L;
}

