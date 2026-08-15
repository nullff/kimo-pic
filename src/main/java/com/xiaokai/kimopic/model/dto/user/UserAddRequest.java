package com.xiaokai.kimopic.model.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "创建用户请求")
@Data
public class UserAddRequest implements Serializable {

    /**
     * 用户昵称
     */
    @Schema(description = "用户昵称", example = "kimo")
    private String userName;

    /**
     * 账号
     */
    @Schema(description = "账号", example = "kimo")
    private String userAccount;

    /**
     * 用户头像
     */
    @Schema(description = "用户头像 URL")
    private String userAvatar;

    /**
     * 用户简介
     */
    @Schema(description = "用户简介")
    private String userProfile;

    /**
     * 用户角色: user, admin
     */
    @Schema(description = "用户角色", example = "user")
    private String userRole;

    private static final long serialVersionUID = 1L;
}
