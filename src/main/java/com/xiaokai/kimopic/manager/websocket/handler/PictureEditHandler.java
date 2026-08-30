package com.xiaokai.kimopic.manager.websocket.handler;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.xiaokai.kimopic.manager.auth.StpKit;
import com.xiaokai.kimopic.manager.websocket.disruptor.PictureEditEventProducer;
import com.xiaokai.kimopic.manager.websocket.model.PictureEditActionEnum;
import com.xiaokai.kimopic.manager.websocket.model.PictureEditMessageTypeEnum;
import com.xiaokai.kimopic.manager.websocket.model.PictureEditRequestMessage;
import com.xiaokai.kimopic.manager.websocket.model.PictureEditResponseMessage;
import com.xiaokai.kimopic.model.entity.User;
import com.xiaokai.kimopic.service.UserService;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class PictureEditHandler extends TextWebSocketHandler {
    // 每张图片的编辑状态，key: pictureId, value: 当前正在编辑的用户 ID
    private final Map<Long, Long> pictureEditingUsers = new ConcurrentHashMap<>();

    // 保存所有连接的会话，key: pictureId, value: 用户会话集合
    private final Map<Long, Set<WebSocketSession>> pictureSessions = new ConcurrentHashMap<>();

    // 保存所有用户的会话，key: userId, value: 用户会话集合（用于退出登录时主动断开）
    private final Map<Long, Set<WebSocketSession>> userSessions = new ConcurrentHashMap<>();

    /**
     * 登录态失效时的 WebSocket 关闭状态码（4001 为自定义业务关闭码）
     */
    private static final CloseStatus LOGIN_EXPIRED_CLOSE_STATUS = new CloseStatus(4001, "登录状态已失效");

    /**
     * 编辑操作记录 Redis key 前缀（完整 key = 前缀 + pictureId）
     */
    private static final String PICTURE_EDIT_ACTION_KEY_PREFIX = "kimo:ws:picture:edit:action:";

    /**
     * 当前编辑者状态 Redis key 前缀（完整 key = 前缀 + pictureId）
     */
    private static final String PICTURE_EDITING_USER_KEY_PREFIX = "kimo:ws:picture:edit:editing:";

    /**
     * 编辑记录与编辑者状态的过期时间（秒），每次写入刷新，仅作免清理的兜底
     */
    private static final long EDIT_RECORD_TTL_SECONDS = 24 * 60 * 60;

    /**
     * 统一序列化：将 Long 类型转为 String，解决丢失精度问题（广播与持久化共用）
     */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new SimpleModule()
                    .addSerializer(Long.class, ToStringSerializer.instance)
                    .addSerializer(Long.TYPE, ToStringSerializer.instance));

    @Resource
    private UserService userService;

    @Resource
    private PictureEditEventProducer pictureEditEventProducer;

    @Resource
    private StringRedisTemplate stringRedisTemplate;


    /**
     * 广播消息给所有连接的会话，除开指定的会话
     * @param pictureId 图片 ID
     * @param pictureEditResponseMessage 消息内容
     * @param excludeSession 排除的会话
     * @throws Exception
     */
    private void broadcastToPicture(Long pictureId, PictureEditResponseMessage pictureEditResponseMessage, WebSocketSession excludeSession) throws Exception {
        Set<WebSocketSession> sessionSet = pictureSessions.get(pictureId);
        if (CollUtil.isNotEmpty(sessionSet)) {
            // 序列化为 JSON 字符串（Long 转 String 防止精度丢失）
            String message = OBJECT_MAPPER.writeValueAsString(pictureEditResponseMessage);
            TextMessage textMessage = new TextMessage(message);
            for (WebSocketSession session : sessionSet) {
                // 排除掉的 session 不发送
                if (excludeSession != null && excludeSession.equals(session)) {
                    continue;
                }
                if (session.isOpen()) {
                    session.sendMessage(textMessage);
                }
            }
        }
    }

    // 全部广播
    private void broadcastToPicture(Long pictureId, PictureEditResponseMessage pictureEditResponseMessage) throws Exception {
        broadcastToPicture(pictureId, pictureEditResponseMessage, null);
    }


    /**
     * 处理 WebSocket 连接建立事件
     * @param session 会话
     * @throws Exception
     */
    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        // 保存会话到集合中
        User user = (User) session.getAttributes().get("user");
        Long pictureId = (Long) session.getAttributes().get("pictureId");
        pictureSessions.putIfAbsent(pictureId, ConcurrentHashMap.newKeySet());
        pictureSessions.get(pictureId).add(session);
        // 记录用户维度的会话，便于退出登录时主动断开
        userSessions.computeIfAbsent(user.getId(), k -> ConcurrentHashMap.newKeySet()).add(session);

        // 回放该图片的历史编辑操作，让新加入的用户看到最新的编辑状态
        replayEditActions(session, pictureId);

        // 提示当前正在编辑的用户（若存在且非本人）
        notifyCurrentEditor(session, user, pictureId);

        // 构造响应
        PictureEditResponseMessage pictureEditResponseMessage = new PictureEditResponseMessage();
        pictureEditResponseMessage.setType(PictureEditMessageTypeEnum.INFO.getValue());
        String message = String.format("%s加入编辑", user.getUserName());
        pictureEditResponseMessage.setMessage(message);
        pictureEditResponseMessage.setUser(userService.getUserVO(user));
        // 广播给同一张图片的用户
        broadcastToPicture(pictureId, pictureEditResponseMessage);
    }

    /**
     * 处理进入编辑请求
     * @param pictureEditRequestMessage 消息内容
     * @param session 会话
     * @param user 用户
     * @param pictureId 图片 ID
     * @throws Exception
     */
    public void handleEnterEditMessage(PictureEditRequestMessage pictureEditRequestMessage, WebSocketSession session, User user, Long pictureId) throws Exception {
        // 没有用户正在编辑该图片，才能进入编辑
        if (!pictureEditingUsers.containsKey(pictureId)) {
            // 设置当前用户为编辑用户
            pictureEditingUsers.put(pictureId, user.getId());
            // 同步编辑者状态到 Redis（持久化，供新用户提示与重启/多实例恢复）
            persistEditingUser(pictureId, user.getId());
            PictureEditResponseMessage pictureEditResponseMessage = new PictureEditResponseMessage();
            pictureEditResponseMessage.setType(PictureEditMessageTypeEnum.ENTER_EDIT.getValue());
            String message = String.format("%s开始编辑图片", user.getUserName());
            pictureEditResponseMessage.setMessage(message);
            pictureEditResponseMessage.setUser(userService.getUserVO(user));
            broadcastToPicture(pictureId, pictureEditResponseMessage);
        }
    }

    /**
     * 处理编辑动作请求,编辑操作只需要同步给其他用户，不需要同步给当前正在编辑的用户
     * @param pictureEditRequestMessage 消息内容
     * @param session 会话
     * @param user 用户
     * @param pictureId 图片 ID
     * @throws Exception
     */
    public void handleEditActionMessage(PictureEditRequestMessage pictureEditRequestMessage, WebSocketSession session, User user, Long pictureId) throws Exception {
        Long editingUserId = pictureEditingUsers.get(pictureId);
        String editAction = pictureEditRequestMessage.getEditAction();
        PictureEditActionEnum actionEnum = PictureEditActionEnum.getEnumByValue(editAction);
        if (actionEnum == null) {
            return;
        }
        // 确认是当前编辑者
        if (editingUserId != null && editingUserId.equals(user.getId())) {
            PictureEditResponseMessage pictureEditResponseMessage = new PictureEditResponseMessage();
            pictureEditResponseMessage.setType(PictureEditMessageTypeEnum.EDIT_ACTION.getValue());
            String message = String.format("%s执行%s", user.getUserName(), actionEnum.getText());
            pictureEditResponseMessage.setMessage(message);
            pictureEditResponseMessage.setEditAction(editAction);
            pictureEditResponseMessage.setUser(userService.getUserVO(user));
            // 持久化编辑操作记录到 Redis，供新加入的用户回放最新编辑状态
            persistEditAction(pictureId, pictureEditResponseMessage);
            // 广播给除了当前客户端之外的其他用户，否则会造成重复编辑
            broadcastToPicture(pictureId, pictureEditResponseMessage, session);
        }
    }

    /**
     * 处理退出编辑请求
     * @param pictureEditRequestMessage 消息内容
     * @param session 会话
     * @param user 用户
     * @param pictureId 图片 ID
     * @throws Exception
     */
    public void handleExitEditMessage(PictureEditRequestMessage pictureEditRequestMessage, WebSocketSession session, User user, Long pictureId) throws Exception {
        Long editingUserId = pictureEditingUsers.get(pictureId);
        if (editingUserId != null && editingUserId.equals(user.getId())) {
            // 移除当前用户的编辑状态
            pictureEditingUsers.remove(pictureId);
            // 同步清理 Redis 中的编辑者状态
            removeEditingUser(pictureId);
            // 构造响应，发送退出编辑的消息通知
            PictureEditResponseMessage pictureEditResponseMessage = new PictureEditResponseMessage();
            pictureEditResponseMessage.setType(PictureEditMessageTypeEnum.EXIT_EDIT.getValue());
            String message = String.format("%s退出编辑图片", user.getUserName());
            pictureEditResponseMessage.setMessage(message);
            pictureEditResponseMessage.setUser(userService.getUserVO(user));
            broadcastToPicture(pictureId, pictureEditResponseMessage);
        }
    }


    /**
     * 处理 WebSocket 消息，根据消息类型调用对应的方法
     * @param session 会话
     * @param message 消息
     * @throws Exception
     */

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        // 将消息解析为 PictureEditMessage
        PictureEditRequestMessage pictureEditRequestMessage = JSONUtil.toBean(message.getPayload(), PictureEditRequestMessage.class);
        // 从 Session 属性中获取公共参数
        Map<String, Object> attributes = session.getAttributes();
        User user = (User) attributes.get("user");
        Long pictureId = (Long) attributes.get("pictureId");
        // 校验用户登录态，退出登录/会话失效后禁止继续编辑，并主动断开连接
        if (!checkUserLogin(user)) {
            closeSessionForLoginExpired(session);
            return;
        }
        // 生产消息
        pictureEditEventProducer.publishEvent(pictureEditRequestMessage, session, user, pictureId);
    }



    /**
     * 处理 WebSocket 连接关闭事件，移除会话并广播给其他用户
     * @param session 会话
     * @param status 关闭状态
     * @throws Exception
     */
    @Override
    public void afterConnectionClosed(WebSocketSession session, @NotNull CloseStatus status) throws Exception {
        Map<String, Object> attributes = session.getAttributes();
        Long pictureId = (Long) attributes.get("pictureId");
        User user = (User) attributes.get("user");
        // 移除当前用户的编辑状态
        handleExitEditMessage(null, session, user, pictureId);

        // 删除会话
        Set<WebSocketSession> sessionSet = pictureSessions.get(pictureId);
        if (sessionSet != null) {
            sessionSet.remove(session);
            if (sessionSet.isEmpty()) {
                pictureSessions.remove(pictureId);
            }
        }
        // 移除用户维度的会话
        Set<WebSocketSession> userSessionSet = userSessions.get(user.getId());
        if (userSessionSet != null) {
            userSessionSet.remove(session);
            if (userSessionSet.isEmpty()) {
                userSessions.remove(user.getId());
            }
        }

        // 响应
        PictureEditResponseMessage pictureEditResponseMessage = new PictureEditResponseMessage();
        pictureEditResponseMessage.setType(PictureEditMessageTypeEnum.INFO.getValue());
        String message = String.format("%s离开编辑", user.getUserName());
        pictureEditResponseMessage.setMessage(message);
        pictureEditResponseMessage.setUser(userService.getUserVO(user));
        broadcastToPicture(pictureId, pictureEditResponseMessage);
    }

    /**
     * 关闭指定用户的所有 WebSocket 连接（用户退出登录时调用，防止退出后仍可继续协同编辑）
     *
     * @param userId 用户 ID
     */
    public void closeSessionsByUserId(Long userId) {
        Set<WebSocketSession> sessionSet = userSessions.get(userId);
        if (CollUtil.isEmpty(sessionSet)) {
            return;
        }
        log.info("退出登录，关闭用户 {} 的 WebSocket 连接，共 {} 个", userId, sessionSet.size());
        for (WebSocketSession session : sessionSet) {
            closeSessionForLoginExpired(session);
        }
        // 关闭是异步的，afterConnectionClosed 会做兜底清理，这里直接移除映射
        userSessions.remove(userId);
    }

    /**
     * 关闭单个 WebSocket 会话（登录态失效场景）
     *
     * @param session 会话
     */
    private void closeSessionForLoginExpired(WebSocketSession session) {
        if (session != null && session.isOpen()) {
            try {
                session.close(LOGIN_EXPIRED_CLOSE_STATUS);
            } catch (Exception e) {
                log.warn("关闭 WebSocket 会话失败，sessionId: {}", session.getId(), e);
            }
        }
    }

    /**
     * 校验用户登录态是否有效（基于 Sa-Token 会话，退出登录后返回 false）
     *
     * @param user 用户
     * @return 登录态有效返回 true
     */
    private boolean checkUserLogin(User user) {
        if (user == null) {
            return false;
        }
        try {
            return StpKit.SPACE.isLogin(user.getId());
        } catch (Exception e) {
            log.warn("校验用户登录态失败，userId: {}", user.getId(), e);
            return false;
        }
    }

    /**
     * 回放该图片的历史编辑操作记录给新加入的用户（仅发送给该会话，不广播）
     *
     * @param session   新用户会话
     * @param pictureId 图片 ID
     */
    private void replayEditActions(WebSocketSession session, Long pictureId) {
        List<String> history = stringRedisTemplate.opsForList().range(getEditActionKey(pictureId), 0, -1);
        if (CollUtil.isNotEmpty(history)) {
            for (String json : history) {
                if (!session.isOpen()) {
                    break;
                }
                try {
                    session.sendMessage(new TextMessage(json));
                } catch (Exception e) {
                    log.error("回放编辑操作失败，pictureId: {}", pictureId, e);
                    break;
                }
            }
        }
    }

    /**
     * 提示新加入的用户当前正在编辑的用户（若存在且非本人），使其感知编辑状态
     *
     * @param session   新用户会话
     * @param loginUser 新加入的用户
     * @param pictureId 图片 ID
     */
    private void notifyCurrentEditor(WebSocketSession session, User loginUser, Long pictureId) {
        String editingUserId = stringRedisTemplate.opsForValue().get(getEditingUserKey(pictureId));
        if (StrUtil.isBlank(editingUserId) || editingUserId.equals(String.valueOf(loginUser.getId()))) {
            return;
        }
        User editor = userService.getById(editingUserId);
        if (editor == null) {
            return;
        }
        PictureEditResponseMessage pictureEditResponseMessage = new PictureEditResponseMessage();
        pictureEditResponseMessage.setType(PictureEditMessageTypeEnum.INFO.getValue());
        String message = String.format("%s正在编辑图片", editor.getUserName());
        pictureEditResponseMessage.setMessage(message);
        pictureEditResponseMessage.setUser(userService.getUserVO(editor));
        try {
            session.sendMessage(new TextMessage(OBJECT_MAPPER.writeValueAsString(pictureEditResponseMessage)));
        } catch (Exception e) {
            log.error("提示当前编辑者失败，pictureId: {}", pictureId, e);
        }
    }

    /**
     * 持久化编辑操作记录到 Redis（RPUSH 追加 + 刷新过期时间），Redis 异常不影响广播主流程
     *
     * @param pictureId                  图片 ID
     * @param pictureEditResponseMessage 编辑操作响应消息
     */
    private void persistEditAction(Long pictureId, PictureEditResponseMessage pictureEditResponseMessage) {
        try {
            String key = getEditActionKey(pictureId);
            stringRedisTemplate.opsForList().rightPush(key, OBJECT_MAPPER.writeValueAsString(pictureEditResponseMessage));
            stringRedisTemplate.expire(key, EDIT_RECORD_TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("持久化编辑操作记录失败，pictureId: {}", pictureId, e);
        }
    }

    /**
     * 同步当前编辑者状态到 Redis（带兜底过期时间）
     *
     * @param pictureId 图片 ID
     * @param userId    当前编辑者用户 ID
     */
    private void persistEditingUser(Long pictureId, Long userId) {
        try {
            stringRedisTemplate.opsForValue()
                    .set(getEditingUserKey(pictureId), String.valueOf(userId), EDIT_RECORD_TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("同步编辑者状态失败，pictureId: {}", pictureId, e);
        }
    }

    /**
     * 清理 Redis 中的编辑者状态
     *
     * @param pictureId 图片 ID
     */
    private void removeEditingUser(Long pictureId) {
        try {
            stringRedisTemplate.delete(getEditingUserKey(pictureId));
        } catch (Exception e) {
            log.warn("清理编辑者状态失败，pictureId: {}", pictureId, e);
        }
    }

    /**
     * 编辑操作记录 key
     */
    private String getEditActionKey(Long pictureId) {
        return PICTURE_EDIT_ACTION_KEY_PREFIX + pictureId;
    }

    /**
     * 当前编辑者状态 key
     */
    private String getEditingUserKey(Long pictureId) {
        return PICTURE_EDITING_USER_KEY_PREFIX + pictureId;
    }




}

