package com.xiaokai.kimopic.model.dto.picture;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "图片上传请求")
@Data
public class PictureUploadRequest implements Serializable {

    /**
     * 图片 id（用于修改）
     */
    @Schema(description = "图片 id（不为空时表示重新上传更新）")
    private Long id;
    /**
     * 图片 url
     */
    @Schema(description = "图片url")
    private String fileUrl;

    /**
     * 图片名称
     */
    @Schema(description = "图片名称")
    private String picName;

    /**
     * 空间 id
     */
    @Schema(description = "空间 id")
    private Long spaceId;


    private static final long serialVersionUID = 1L;
}

