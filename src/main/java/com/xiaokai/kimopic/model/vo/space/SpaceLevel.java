package com.xiaokai.kimopic.model.vo.space;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
@Schema(description = "空间级别信息")
public class SpaceLevel {

    private int value;

    private String text;

    private long maxCount;

    private long maxSize;
}

