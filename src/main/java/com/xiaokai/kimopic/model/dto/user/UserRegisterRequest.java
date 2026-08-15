package com.xiaokai.kimopic.model.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "用户注册请求")
@Data
public class UserRegisterRequest implements Serializable {

    private static final long serialVersionUID = 3191241716373120793L;

    /**
     * 账号
     */
    @Schema(description = "账号", example = "kimo")
    private String userAccount;

    /**
     * 密码
     */
    @Schema(description = "密码", example = "12345678")
    private String userPassword;

    /**
     * 确认密码
     */
    @Schema(description = "确认密码", example = "12345678")
    private String checkPassword;
}
