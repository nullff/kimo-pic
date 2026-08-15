package com.xiaokai.kimopic.common;

import com.xiaokai.kimopic.exception.ErrorCode;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "通用响应封装")
@Data
public class BaseResponse<T> implements Serializable {

    @Schema(description = "状态码", example = "0")
    private int code;

    @Schema(description = "响应数据")
    private T data;

    @Schema(description = "提示信息")
    private String message;

    public BaseResponse(int code, T data, String message) {
        this.code = code;
        this.data = data;
        this.message = message;
    }

    public BaseResponse(int code, T data) {
        this(code, data, "");
    }

    public BaseResponse(ErrorCode errorCode) {
        this(errorCode.getCode(), null, errorCode.getMessage());
    }
}


