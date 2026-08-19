package com.xiaokai.kimopic.model.dto.analyze;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "空间大小分析请求参数")

public class SpaceSizeAnalyzeRequest extends SpaceAnalyzeRequest {

}

