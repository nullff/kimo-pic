package com.xiaokai.kimopic.model.dto.spaceuser;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Data
@Schema(description = "编辑空间用户请求")
public class SpaceUserEditRequest implements Serializable {

    /**
     * id
     */
    @Schema(description = "空间用户id")
    private Long id;

    /**
     * 空间角色：viewer/editor/admin
     */
    @Schema(description = "空间角色：viewer/editor/admin")
    private String spaceRole;

    private static final long serialVersionUID = 1L;
}

