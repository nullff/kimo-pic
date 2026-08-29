package com.xiaokai.kimopic.manager.websocket.model;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "图片协同编辑请求消息")

public class PictureEditRequestMessage {

    /**
     * 消息类型，例如 "ENTER_EDIT", "EXIT_EDIT", "EDIT_ACTION"
     */
    @Schema(description = "消息类型，例如 \"ENTER_EDIT\", \"EXIT_EDIT\", \"EDIT_ACTION\"")
    private String type;

    /**
     * 执行的编辑动作
     */
    @Schema(description = "执行的编辑动作")
    private String editAction;
}

