package com.xiaokai.kimopic.model.dto.picture;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

@Schema(description = "批量编辑图片元数据请求参数")
@Data
public class PictureBatchEditRequest implements Serializable {

    /**
     * 图片 id 列表
     */
    @Schema(description = "图片 id 列表")
    private List<Long> pictureIds;

    /**
     * 分类
     */
    @Schema(description = "分类")
    private String category;

    /**
     * 标签
     */
    @Schema(description = "标签")
    private List<String> tags;

    private static final long serialVersionUID = 1L;
}
