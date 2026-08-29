package com.xiaokai.kimopic.manager.websocket.model;

import com.xiaokai.kimopic.model.vo.user.UserVO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "图片协同编辑响应消息")
public class PictureEditResponseMessage {

    /**
     * 消息类型，例如 "INFO", "ERROR", "ENTER_EDIT", "EXIT_EDIT", "EDIT_ACTION"
     */
    @Schema(description = "消息类型，例如 \"INFO\", \"ERROR\", \"ENTER_EDIT\", \"EXIT_EDIT\", \"EDIT_ACTION\"")
    private String type;

    /**
     * 信息
     */
    @Schema(description = "信息")
    private String message;

    /**
     * 执行的编辑动作
     */
    @Schema(description = "执行的编辑动作")
    private String editAction;

    /**
     * 用户信息
     */
    @Schema(description = "用户信息")
    private UserVO user;
}

