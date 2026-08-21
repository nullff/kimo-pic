package com.xiaokai.kimopic.model.dto.spaceuser;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Data
@Schema(description = "查询空间用户请求")
public class SpaceUserQueryRequest implements Serializable {


    /**
     * ID
     */
    @Schema(description = "ID")
    private Long id;


    /**
     * 空间 ID
     */
    @Schema(description = "空间 ID")
    private Long spaceId;


    /**
     * 用户 ID
     */
    @Schema(description = "用户 ID")
    private Long userId;


    /**
     * 空间角色：viewer/editor/admin
     */
    @Schema(description = "空间角色：viewer/editor/admin")
    private String spaceRole;

    private static final long serialVersionUID = 1L;
}

