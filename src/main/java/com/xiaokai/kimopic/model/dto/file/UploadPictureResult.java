package com.xiaokai.kimopic.model.dto.file;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "图片上传结果")
@Data
public class UploadPictureResult {

    /**
     * 图片地址
     */
    @Schema(description = "图片访问地址")
    private String url;

    /**
     * 缩略图地址
     */
    @Schema(description = "缩略图访问地址")
    private String thumbnailUrl;

    /**
     * 图片名称
     */
    @Schema(description = "图片名称")
    private String picName;

    /**
     * 文件体积
     */
    @Schema(description = "文件体积（字节）")
    private Long picSize;

    /**
     * 图片宽度
     */
    @Schema(description = "图片宽度")
    private int picWidth;

    /**
     * 图片高度
     */
    @Schema(description = "图片高度")
    private int picHeight;

    /**
     * 图片宽高比
     */
    @Schema(description = "图片宽高比")
    private Double picScale;

    /**
     * 图片格式
     */
    @Schema(description = "图片格式", example = "jpg")
    private String picFormat;

    /**
     * 图片主色调
     */
    @Schema(description = "图片主色调")
    private String picColor;
}
