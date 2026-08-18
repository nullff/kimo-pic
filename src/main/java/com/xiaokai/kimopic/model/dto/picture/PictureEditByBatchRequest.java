package com.xiaokai.kimopic.model.dto.picture;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

@Schema(description = "批量编辑图片请求参数")
@Data
public class PictureEditByBatchRequest implements Serializable {

    /**
     * 图片 id 列表
     */
    @Schema(description = "图片 id 列表")
    private List<Long> pictureIdList;

    /**
     * 空间 id
     */
    @Schema(description = "空间 id")
    private Long spaceId;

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

    /**
     * 重命名规则（支持 {序号} 动态变量，如 "风景_{序号}"）
     */
    @Schema(description = "重命名规则，支持 {序号} 动态变量")
    private String nameRule;

    private static final long serialVersionUID = 1L;
}

