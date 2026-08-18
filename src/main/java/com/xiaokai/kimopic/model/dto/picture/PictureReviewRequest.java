package com.xiaokai.kimopic.model.dto.picture;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "图片审核请求参数")
@Data
public class PictureReviewRequest implements Serializable {

    /**
     * id
     */
    @Schema(description = "图片 id")
    private Long id;

    /**
     * 状态：0-待审核, 1-通过, 2-拒绝
     */
    @Schema(description = "审核状态：0-待审核, 1-通过, 2-拒绝")
    private Integer reviewStatus;

    /**
     * 审核信息
     */
    @Schema(description = "审核信息")
    private String reviewMessage;


    private static final long serialVersionUID = 1L;
}

