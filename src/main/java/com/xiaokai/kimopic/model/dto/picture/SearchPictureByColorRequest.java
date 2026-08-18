package com.xiaokai.kimopic.model.dto.picture;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "根据图片主色调搜索图片请求参数")
@Data
public class SearchPictureByColorRequest implements Serializable {

    /**
     * 图片主色调
     */
    @Schema(description = "图片主色调")
    private String picColor;

    /**
     * 空间 id
     */
    @Schema(description = "空间 id")
    private Long spaceId;

    private static final long serialVersionUID = 1L;
}

