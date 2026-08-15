package com.xiaokai.kimopic.model.dto.picture;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

@Schema(description = "更新图片请求")
@Data
public class PictureUpdateRequest implements Serializable {

    /**
     * id
     */
    @Schema(description = "图片 id", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long id;

    /**
     * 图片名称
     */
    @Schema(description = "图片名称")
    private String name;

    /**
     * 简介
     */
    @Schema(description = "图片简介")
    private String introduction;

    /**
     * 分类
     */
    @Schema(description = "图片分类")
    private String category;

    /**
     * 标签
     */
    @Schema(description = "图片标签列表")
    private List<String> tags;

    private static final long serialVersionUID = 1L;
}

