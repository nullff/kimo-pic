package com.xiaokai.kimopic.model.dto.space;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "空间添加请求参数")
@Data
public class SpaceAddRequest implements Serializable {

    /**
     * 空间名称
     */
    @Schema(description = "空间名称")
    private String spaceName;

    /**
     * 空间级别：0-普通版 1-专业版 2-旗舰版
     */
    @Schema(description = "空间级别：0-普通版 1-专业版 2-旗舰版")
    private Integer spaceLevel;

    /**
     * 空间类型：0-私有 1-团队
     */
    @Schema(description = "空间类型：0-私有 1-团队")
    private Integer spaceType;

    private static final long serialVersionUID = 1L;
}

