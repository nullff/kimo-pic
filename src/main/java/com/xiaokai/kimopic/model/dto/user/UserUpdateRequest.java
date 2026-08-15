package com.xiaokai.kimopic.model.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "更新用户请求")
@Data
public class UserUpdateRequest implements Serializable {

    /**
     * id
     */
    @Schema(description = "用户 id", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long id;

    /**
     * 用户昵称
     */
    @Schema(description = "用户昵称", example = "kimo")
    private String userName;

    /**
     * 用户头像
     */
    @Schema(description = "用户头像 URL")
    private String userAvatar;

    /**
     * 简介
     */
    @Schema(description = "用户简介")
    private String userProfile;

    /**
     * 用户角色：user/admin
     */
    @Schema(description = "用户角色", example = "user")
    private String userRole;

    private static final long serialVersionUID = 1L;
}
