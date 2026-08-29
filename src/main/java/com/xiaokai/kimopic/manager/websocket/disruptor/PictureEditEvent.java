package com.xiaokai.kimopic.manager.websocket.disruptor;

import com.xiaokai.kimopic.manager.websocket.model.PictureEditRequestMessage;
import com.xiaokai.kimopic.model.entity.User;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.springframework.web.socket.WebSocketSession;

@Data
@Schema(description = "Disruptor 图片编辑事件")
public class PictureEditEvent {

    /**
     * 消息
     */
    @Schema(description = "图片编辑请求消息")
    private PictureEditRequestMessage pictureEditRequestMessage;

    /**
     * 当前用户的 session
     */
    @Schema(description = "当前用户的 session")
    private WebSocketSession session;

    /**
     * 当前用户
     */
    @Schema(description = "当前用户")
    private User user;

    /**
     * 图片 id
     */
    @Schema(description = "图片 id")
    private Long pictureId;

}

