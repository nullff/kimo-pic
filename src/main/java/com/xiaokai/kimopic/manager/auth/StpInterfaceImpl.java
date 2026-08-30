package com.xiaokai.kimopic.manager.auth;

import cn.dev33.satoken.stp.StpInterface;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.ContentType;
import cn.hutool.http.Header;
import cn.hutool.json.JSONUtil;
import com.xiaokai.kimopic.exception.BusinessException;
import com.xiaokai.kimopic.exception.ErrorCode;
import com.xiaokai.kimopic.exception.ThrowUtils;
import com.xiaokai.kimopic.manager.auth.model.SpaceUserPermissionConstant;
import com.xiaokai.kimopic.model.entity.Picture;
import com.xiaokai.kimopic.model.entity.Space;
import com.xiaokai.kimopic.model.entity.SpaceUser;
import com.xiaokai.kimopic.model.entity.User;
import com.xiaokai.kimopic.model.enums.SpaceRoleEnum;
import com.xiaokai.kimopic.model.enums.SpaceTypeEnum;
import com.xiaokai.kimopic.service.PictureService;
import com.xiaokai.kimopic.service.SpaceService;
import com.xiaokai.kimopic.service.SpaceUserService;
import com.xiaokai.kimopic.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.util.*;

import static com.xiaokai.kimopic.constant.UserConstant.USER_LOGIN_STATE;

/**
 * 自定义权限加载接口实现类
 */
@Component    // 保证此类被 SpringBoot 扫描，完成 Sa-Token 的自定义权限验证扩展
public class StpInterfaceImpl implements StpInterface {

    @Value("${server.servlet.context-path}")
    private String contextPath;

    @Resource
    private SpaceUserAuthManager spaceUserAuthManager;
    @Resource
    private SpaceUserService spaceUserService;
    @Resource
    private PictureService pictureService;
    @Resource
    private UserService userService;
    @Resource
    private SpaceService spaceService;

    /**
     * 返回一个账号所拥有的权限码集合
     */
    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        // 判断loginType,仅对类型为“space”进行权限校验
        if (!StpKit.SPACE_TYPE.equals(loginType)){
            return new ArrayList<>();
        }
        // 管理员权限集合
        List<String> ADMIN_PERMISSIONS = spaceUserAuthManager.getPermissionsByRole(SpaceRoleEnum.ADMIN.getValue());

        //获取请求的上下文对象
        SpaceUserAuthContext authContext = getAuthContextByRequest();
        // 如果上下文所有对象都为空，表示查询公共图库，可以通过
        if (isAllFieldsNull(authContext)){
            return ADMIN_PERMISSIONS;
        }

        // 获取userId
        User loginUser = (User) StpKit.SPACE.getSessionByLoginId(loginId).get(USER_LOGIN_STATE);
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NOT_LOGIN_ERROR, "未登录");
        Long userId = loginUser.getId();

        // 优先从上下文获取spaceUser对象
        SpaceUser spaceUser = authContext.getSpaceUser();
        if (spaceUser != null) {
            return spaceUserAuthManager.getPermissionsByRole(spaceUser.getSpaceRole());
        }

        // 如果有spaceUserId,那么必然是团队空间，通过数据库查询SpaceUser对象
        Long spaceUserId = authContext.getSpaceUserId();
        if (spaceUserId != null) {
            spaceUser = spaceUserService.getById(spaceUserId);
            ThrowUtils.throwIf(spaceUser == null, ErrorCode.NOT_FOUND_ERROR, "空间用户不存在");
            // 取出当前登录用户对应的spaceUser
            SpaceUser loginSpaceUser = spaceUserService.lambdaQuery()
                    .eq(SpaceUser::getSpaceId, spaceUser.getSpaceId())
                    .eq(SpaceUser::getUserId, userId)
                    .one();
            if (loginSpaceUser == null) {
                // 兜底：登录用户不是该空间成员（如全局管理员、私有空间创建人），按空间类型统一判权
                Space space = spaceService.getById(spaceUser.getSpaceId());
                ThrowUtils.throwIf(space == null, ErrorCode.NOT_FOUND_ERROR, "空间不存在");
                return spaceUserAuthManager.getPermissionList(space, loginUser);
            }
            return spaceUserAuthManager.getPermissionsByRole(loginSpaceUser.getSpaceRole());
        }

        // 如果没有spaceUserId，尝试通过spaceId或者pictureId获取space对象并处理
        Long spaceId = authContext.getSpaceId();
        if (spaceId == null) {
            // 如果没有spaceId，通过pictureId获取Picture对象和Space对象
            Long pictureId = authContext.getPictureId();
            // 图片id也没有，则默认通过权限校验
            if (pictureId == null) {
                return ADMIN_PERMISSIONS;
            }
            // 数据库查询Picture信息
            Picture picture = pictureService.lambdaQuery()
                    .eq(Picture::getId, pictureId)
                    .select(Picture::getId, Picture::getSpaceId, Picture::getUserId)
                    .one();
            ThrowUtils.throwIf(picture ==null, ErrorCode.NOT_FOUND_ERROR,"未找到图片信息");
            spaceId = picture.getSpaceId();

            // 公共图库，仅本人和管理员可操作
            if (spaceId == null) {
                if (picture.getUserId().equals(userId) || userService.isAdmin(loginUser)){
                    return ADMIN_PERMISSIONS;
                } else {
                    // 不是自己的图片仅可查看
                    return Collections.singletonList(SpaceUserPermissionConstant.PICTURE_VIEW);
                }
            }
        }

        //获取Space对象
        Space space = spaceService.getById(spaceId);
        ThrowUtils.throwIf(space == null, ErrorCode.NOT_FOUND_ERROR, "空间不存在");
        // 根据Space类型判断权限
        if (space.getSpaceType() == SpaceTypeEnum.PRIVATE.getValue()) {
            // 私有空间，仅本人或管理员有权限
            if (space.getUserId().equals(userId) || userService.isAdmin(loginUser)) {
                return ADMIN_PERMISSIONS;
            } else {
                return new ArrayList<>();
            }
        } else {
            // 团队空间，需要查询spaceUser并获取角色和权限
            spaceUser = spaceUserService.lambdaQuery()
                    .eq(SpaceUser::getSpaceId, spaceId)
                    .eq(SpaceUser::getUserId, userId)
                    .one();

            if (spaceUser == null) {
                // 兜底：全局管理员不受团队空间成员限制，拥有全部权限
                if (userService.isAdmin(loginUser)) {
                    return ADMIN_PERMISSIONS;
                }
                return new ArrayList<>();
            }
            return spaceUserAuthManager.getPermissionsByRole(spaceUser.getSpaceRole());

        }
    }

    /**
     * 返回一个账号所拥有的角色标识集合 (权限与角色可分开校验)
     */
    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        // 本 list 仅做模拟，实际项目中要根据具体业务逻辑来查询角色
        List<String> list = new ArrayList<String>();
        return list;
    }

    /**
     * 根据反射获取所有字段并判断是否全部为空
     */
    private boolean isAllFieldsNull(Object object) {
        if (object == null) {
            return true; // 对象本身为空
        }
        // 获取所有字段并判断是否所有字段都为空
        return Arrays.stream(ReflectUtil.getFields(object.getClass()))
                // 获取字段值
                .map(field -> ReflectUtil.getFieldValue(object, field))
                // 检查是否所有字段都为空
                .allMatch(ObjectUtil::isEmpty);
    }


    /**
     * 从请求中获取上下文对象
     */
    private SpaceUserAuthContext getAuthContextByRequest() {
        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
        String contentType = request.getHeader(Header.CONTENT_TYPE.getValue());
        SpaceUserAuthContext authRequest;
        // 兼容get和post操作
        if (ContentType.JSON.getValue().equals(contentType)) {
            // hutool 的 ServletUtil 基于 javax.servlet，无法兼容 Spring Boot 3 的 jakarta.servlet，改用 hutool-core 的 IoUtil 读取请求体
            String body;
            try {
                body = IoUtil.readUtf8(request.getInputStream());
            } catch (IOException e) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "读取请求体失败");
            }
            authRequest = JSONUtil.toBean(body, SpaceUserAuthContext.class);
        } else {
            // 与 ServletUtil.getParamMap 等价：取每个参数数组的第一个值
            Map<String, String> paramMap = new HashMap<>();
            request.getParameterMap().forEach((key, values) -> paramMap.put(key, values[0]));
            authRequest = BeanUtil.toBean(paramMap, SpaceUserAuthContext.class);
        }
        // 根据请求路径区分id字段的含义
        Long id = authRequest.getId();
        if (ObjectUtil.isNotNull(id)){
            String requestURI = request.getRequestURI();
            String partURI = requestURI.replace(contextPath + "/", "");
            String moduleName = StrUtil.subBefore(partURI, "/", false);
            switch (moduleName) {
                case "picture":
                    authRequest.setPictureId(id);
                    break;
                case "space":
                    authRequest.setSpaceId(id);
                    break;
                case "spaceUser":
                    authRequest.setSpaceUserId(id);
                    break;
                default:
            }
        }
        return authRequest;
    }


}
