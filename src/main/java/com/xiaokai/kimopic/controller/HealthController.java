package com.xiaokai.kimopic.controller;

import com.xiaokai.kimopic.common.BaseResponse;
import com.xiaokai.kimopic.common.ResultUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "健康检查", description = "服务健康状态接口")
@RestController
@RequestMapping("/")
public class HealthController {

    @Operation(summary = "健康检查")
    @GetMapping("/health")
    public BaseResponse<String> health() {
        return ResultUtils.success("ok");
    }
}
