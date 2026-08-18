package com.xiaokai.kimopic.model.dto.picture;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "根据图片搜索图片请求参数")
@Data
public class SearchPictureByPictureRequest implements Serializable {

    /**
     * 图片 id
     */
    @Schema(description = "图片 id")
    private Long pictureId;

    private static final long serialVersionUID = 1L;
}

