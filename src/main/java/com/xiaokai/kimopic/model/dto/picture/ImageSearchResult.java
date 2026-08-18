package com.xiaokai.kimopic.model.dto.picture;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 图片搜索结果
 */
@Schema(description = "以图搜图结果")
@Data
public class ImageSearchResult {

    /**
     * 缩略图地址
     */
    @Schema(description = "缩略图地址")
    private String thumbUrl;

    /**
     * 来源地址
     */
    @Schema(description = "来源地址")
    private String fromUrl;
}
