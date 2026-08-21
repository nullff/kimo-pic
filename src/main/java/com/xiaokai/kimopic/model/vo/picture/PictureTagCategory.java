package com.xiaokai.kimopic.model.vo.picture;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Schema(description = "图片标签与分类列表")
@Data
public class PictureTagCategory {
    @Schema(description = "标签列表")
    private List<String> tagList;
    @Schema(description = "分类列表")
    private List<String> categoryList;
}
