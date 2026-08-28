package com.xiaokai.kimopic.service.impl;


import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xiaokai.kimopic.exception.BusinessException;
import com.xiaokai.kimopic.exception.ErrorCode;
import com.xiaokai.kimopic.exception.ThrowUtils;
import com.xiaokai.kimopic.manager.file.CosManager;
import com.xiaokai.kimopic.mapper.SpaceMapper;
import com.xiaokai.kimopic.model.dto.space.SpaceAddRequest;
import com.xiaokai.kimopic.model.dto.space.SpaceQueryRequest;
import com.xiaokai.kimopic.model.entity.Picture;
import com.xiaokai.kimopic.model.entity.Space;
import com.xiaokai.kimopic.model.entity.SpaceUser;
import com.xiaokai.kimopic.model.entity.User;

import com.xiaokai.kimopic.model.enums.SpaceLevelEnum;
import com.xiaokai.kimopic.model.enums.SpaceRoleEnum;
import com.xiaokai.kimopic.model.enums.SpaceTypeEnum;
import com.xiaokai.kimopic.model.vo.space.SpaceVO;
import com.xiaokai.kimopic.model.vo.user.UserVO;
import com.xiaokai.kimopic.service.PictureService;
import com.xiaokai.kimopic.service.SpaceService;
import com.xiaokai.kimopic.service.SpaceUserService;
import com.xiaokai.kimopic.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
* @author nullff
* @description 针对表【space(空间)】的数据库操作Service实现
* @createDate 2026-08-16 22:38:47
*/
@Service
@Slf4j
public class SpaceServiceImpl extends ServiceImpl<SpaceMapper, Space>
    implements SpaceService {

    // 用户管理
    @Resource
    private UserService userService;

    // 事务管理
    @Resource
    private TransactionTemplate transactionTemplate;

    // 锁池
    private static final ConcurrentHashMap<Long, Object> LOCK_POOL = new ConcurrentHashMap<>();

    // 图片管理（@Lazy 注入，避免与 PictureServiceImpl 形成循环依赖）
    @Resource
    @Lazy
    private PictureService pictureService;

    // COS 管理（异步清理空间下的图片文件）
    @Resource
    private CosManager cosManager;

    @Resource
    @Lazy
    private SpaceUserService spaceUserService;

    /**
     * 已废弃-创建空间-请改用加锁加事务版本
     *
     * @param spaceAddRequest 空间创建请求（名称 + 级别）
     * @param loginUser       当前登录用户（提供用户 id）
     * @return 新空间 id
     */
    @Override
    @Deprecated
    public long oldCreateSpace(SpaceAddRequest spaceAddRequest, User loginUser) {
        ThrowUtils.throwIf(spaceAddRequest == null, ErrorCode.PARAMS_ERROR);
        // 1. 请求参数转实体
        Space space = new Space();
        BeanUtils.copyProperties(spaceAddRequest, space);
        // 2. 校验参数
        validSpace(space, true);
        // 3. 根据空间级别，填充默认限额
        fillSpaceBySpaceLevel(space);
        // 4. 设置创建用户
        space.setUserId(loginUser.getId());
        // 5. 保存空间
        boolean result = this.save(space);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR, "创建空间失败");
        // 6. 返回新空间 id
        return space.getId();
    }

    @Override
    public long createSpace(SpaceAddRequest spaceAddRequest, User loginUser) {
        ThrowUtils.throwIf(spaceAddRequest == null, ErrorCode.PARAMS_ERROR);
        // 在此处将实体类和 DTO 进行转换
        Space space = new Space();
        BeanUtils.copyProperties(spaceAddRequest, space);
        // 默认值
        if (StrUtil.isBlank(spaceAddRequest.getSpaceName())) {
            space.setSpaceName("默认空间");
        }
        if (spaceAddRequest.getSpaceLevel() == null) {
            space.setSpaceLevel(SpaceLevelEnum.COMMON.getValue());
        }
        if (spaceAddRequest.getSpaceType() == null) {
            space.setSpaceType(SpaceTypeEnum.PRIVATE.getValue());
        }
        // 填充数据
        this.fillSpaceBySpaceLevel(space);
        // 数据校验
        this.validSpace(space, true);
        Long userId = loginUser.getId();
        space.setUserId(userId);
        // 权限校验
        if (SpaceLevelEnum.COMMON.getValue() != space.getSpaceLevel() && !userService.isAdmin(loginUser)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限创建指定级别的空间");
        }
        // 针对用户进行加锁（数据库字段也要设置唯一索引兜底）
        Object lock = LOCK_POOL.computeIfAbsent(userId, key -> new Object());
        synchronized (lock) {
            try {
                Long newSpaceId = transactionTemplate.execute(status -> {
                    if (!userService.isAdmin(loginUser)) {
                        boolean exists = this.lambdaQuery()
                                .eq(Space::getUserId, userId)
                                .eq(Space::getSpaceType, spaceAddRequest.getSpaceType())
                                .exists();

                        ThrowUtils.throwIf(exists, ErrorCode.OPERATION_ERROR, "每个用户每类空间只能创建一个");
                    }


                    // 写入数据库
                    boolean result = this.save(space);
                    ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
                    // 如果是团队空间，关联新增团队成员记录
                    if (SpaceTypeEnum.TEAM.getValue() == spaceAddRequest.getSpaceType()) {
                        SpaceUser spaceUser = new SpaceUser();
                        spaceUser.setSpaceId(space.getId());
                        spaceUser.setUserId(userId);
                        spaceUser.setSpaceRole(SpaceRoleEnum.ADMIN.getValue());
                        result = spaceUserService.save(spaceUser);
                        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR, "创建团队成员记录失败");
                    }
                    // 返回新写入的数据 id
                    return space.getId();

                });

                // 返回新空间 id，使用Optional包装
                return Optional.ofNullable(newSpaceId).orElseThrow(() -> new BusinessException(ErrorCode.OPERATION_ERROR, "创建空间失败"));
            }finally {
                // 释放锁,防止内存泄漏
                LOCK_POOL.remove(userId);
            }
        }
    }

    /**
     * 删除空间（级联删除空间下所有图片，并异步清理 COS 文件）
     *
     * @param spaceId   空间 id
     * @param loginUser 当前登录用户
     */
    @Override
    public void deleteSpace(long spaceId, User loginUser) {
        ThrowUtils.throwIf(spaceId <= 0, ErrorCode.PARAMS_ERROR);
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NO_AUTH_ERROR);
        // 判断是否存在
        Space oldSpace = this.getById(spaceId);
        ThrowUtils.throwIf(oldSpace == null, ErrorCode.NOT_FOUND_ERROR);
        // 仅本人或管理员可删除
        if (!oldSpace.getUserId().equals(loginUser.getId()) && !userService.isAdmin(loginUser)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
        }
        // 查询空间下所有图片（用于级联删除与清理 COS 文件）
        List<Picture> pictureList = pictureService.lambdaQuery()
                .eq(Picture::getSpaceId, spaceId)
                .list();
        // 事务内：删除图片记录 + 删除空间记录
        transactionTemplate.execute(status -> {
            if (CollUtil.isNotEmpty(pictureList)) {
                List<Long> pictureIdList = pictureList.stream()
                        .map(Picture::getId)
                        .collect(Collectors.toList());
                boolean removePictures = pictureService.removeByIds(pictureIdList);
                ThrowUtils.throwIf(!removePictures, ErrorCode.OPERATION_ERROR, "删除空间图片失败");
            }
            boolean result = this.removeById(spaceId);
            ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR, "删除空间失败");
            return true;
        });
        // 异步清理图片文件（原图/压缩图/缩略图）
        pictureList.forEach(picture -> cosManager.deletePictureObjects(picture.getUrl()));
    }

    /**
     * 为所有未创建私人空间的用户批量创建空间（兼容空间功能上线前的存量用户）
     *
     * @param loginUser 当前操作人（仅管理员）
     * @return 统计结果：用户总数 / 未创建空间用户数 / 成功创建数
     */
    @Override
    public Map<String, Long> batchCreateSpaceForAllUsers(User loginUser) {
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NO_AUTH_ERROR);
        // 仅管理员可操作（接口层已校验，此处兜底）
        if (!userService.isAdmin(loginUser)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "仅管理员可操作");
        }
        // 查询所有用户与已创建空间的用户 id 集合
        List<User> userList = userService.list();
        Set<Long> hasSpaceUserIdSet = this.lambdaQuery()
                .select(Space::getUserId)
                .list()
                .stream()
                .map(Space::getUserId)
                .collect(Collectors.toSet());
        // 未创建空间的用户（差集）
        List<User> needCreateUserList = userList.stream()
                .filter(user -> !hasSpaceUserIdSet.contains(user.getId()))
                .collect(Collectors.toList());
        Map<String, Long> resultMap = new HashMap<>();
        resultMap.put("totalUserCount", (long) userList.size());
        resultMap.put("noSpaceUserCount", (long) needCreateUserList.size());
        long createdCount = 0;
        // 逐个创建空间（命名与注册流程保持一致），单个失败不中断整体
        for (User user : needCreateUserList) {
            SpaceAddRequest spaceAddRequest = new SpaceAddRequest();
            String spaceName = StrUtil.isNotBlank(user.getUserAccount())
                    ? user.getUserAccount() + "的空间"
                    : "默认空间";
            spaceAddRequest.setSpaceName(spaceName);
            try {
                long spaceId = this.createSpace(spaceAddRequest, user);
                if (spaceId > 0) {
                    createdCount++;
                }
            } catch (Exception e) {
                // 并发下可能已被其他请求创建，跳过即可
                log.error("为用户 {} 创建空间失败", user.getId(), e);
            }
        }
        resultMap.put("createdCount", createdCount);
        return resultMap;
    }

    /**
     * 构建空间查询条件包装器
     *
     * @param spaceQueryRequest 空间查询请求（支持 id、用户 id、空间名称、空间级别及排序）
     * @return MyBatis-Plus 查询条件包装器，请求为空时返回空包装器
     */
    @Override
    public QueryWrapper<Space> getQueryWrapper(SpaceQueryRequest spaceQueryRequest) {
        QueryWrapper<Space> queryWrapper = new QueryWrapper<>();
        if (spaceQueryRequest == null) {
            return queryWrapper;
        }
        // 从对象中取值
        Long id = spaceQueryRequest.getId();
        Long userId = spaceQueryRequest.getUserId();
        String spaceName = spaceQueryRequest.getSpaceName();
        Integer spaceLevel = spaceQueryRequest.getSpaceLevel();
        Integer spaceType = spaceQueryRequest.getSpaceType();
        String sortField = spaceQueryRequest.getSortField();
        String sortOrder = spaceQueryRequest.getSortOrder();
        queryWrapper.eq(ObjUtil.isNotEmpty(id), "id", id);
        queryWrapper.eq(ObjUtil.isNotEmpty(userId), "userId", userId);
        queryWrapper.like(StrUtil.isNotBlank(spaceName), "spaceName", spaceName);
        queryWrapper.eq(ObjUtil.isNotEmpty(spaceLevel), "spaceLevel", spaceLevel);
        queryWrapper.eq(ObjUtil.isNotEmpty(spaceType), "spaceType", spaceType);
        // 排序
        queryWrapper.orderBy(StrUtil.isNotEmpty(sortField), sortOrder.equals("ascend"), sortField);
        return queryWrapper;
    }

    /**
     * 获取空间 VO（含创建用户信息）
     *
     * @param space   空间实体
     * @param request HTTP 请求
     * @return 空间 VO，已填充创建用户信息
     */
    @Override
    public SpaceVO getSpaceVO(Space space, HttpServletRequest request) {
        // 对象转封装类
        SpaceVO spaceVO = SpaceVO.objToVo(space);
        // 关联查询用户信息
        Long userId = space.getUserId();
        if (userId != null && userId > 0) {
            User user = userService.getById(userId);
            UserVO userVO = userService.getUserVO(user);
            spaceVO.setUser(userVO);
        }
        return spaceVO;
    }

    /**
     * 获取空间 VO 分页（批量填充创建用户信息，避免 N+1 查询）
     *
     * @param spacePage 空间实体分页对象
     * @param request   HTTP 请求
     * @return 空间 VO 分页对象
     */
    @Override
    public Page<SpaceVO> getSpaceVOPage(Page<Space> spacePage, HttpServletRequest request) {
        List<Space> spaceList = spacePage.getRecords();
        Page<SpaceVO> spaceVOPage = new Page<>(spacePage.getCurrent(), spacePage.getSize(), spacePage.getTotal());
        if (CollUtil.isEmpty(spaceList)) {
            return spaceVOPage;
        }
        // 对象列表 => 封装对象列表
        List<SpaceVO> spaceVOList = spaceList.stream().map(SpaceVO::objToVo).collect(Collectors.toList());
        // 1. 关联查询用户信息
        Set<Long> userIdSet = spaceList.stream().map(Space::getUserId).collect(Collectors.toSet());
        Map<Long, List<User>> userIdUserListMap = userService.listByIds(userIdSet).stream()
                .collect(Collectors.groupingBy(User::getId));
        // 2. 填充信息
        spaceVOList.forEach(spaceVO -> {
            Long userId = spaceVO.getUserId();
            User user = null;
            if (userIdUserListMap.containsKey(userId)) {
                user = userIdUserListMap.get(userId).get(0);
            }
            spaceVO.setUser(userService.getUserVO(user));
        });
        spaceVOPage.setRecords(spaceVOList);
        return spaceVOPage;
    }

    @Override
    public void validSpace(Space space, boolean add) {
        ThrowUtils.throwIf(space == null, ErrorCode.PARAMS_ERROR);
        // 从对象中取值
        String spaceName = space.getSpaceName();
        Integer spaceLevel = space.getSpaceLevel();
        SpaceLevelEnum spaceLevelEnum = SpaceLevelEnum.getEnumByValue(spaceLevel);
        Integer spaceType = space.getSpaceType();
        SpaceTypeEnum spaceTypeEnum = SpaceTypeEnum.getEnumByValue(spaceType);
        // 要创建
        if (add) {
            if (StrUtil.isBlank(spaceName)) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR, "空间名称不能为空");
            }
            if (spaceLevel == null) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR, "空间级别不能为空");
            }
            if (spaceType == null) {
                throw new BusinessException(ErrorCode.PARAMS_ERROR, "空间类型不能为空");
            }
        }
        // 修改数据时，如果要改空间级别
        if (spaceLevel != null && spaceLevelEnum == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "空间级别不存在");
        }
        if (StrUtil.isNotBlank(spaceName) && spaceName.length() > 30) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "空间名称过长");
        }
        if (spaceType != null && spaceTypeEnum == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "空间类型不存在");
        }
    }

    @Override
    public void fillSpaceBySpaceLevel(Space space) {
        // 根据空间级别，自动填充限额
        SpaceLevelEnum spaceLevelEnum = SpaceLevelEnum.getEnumByValue(space.getSpaceLevel());
        if (spaceLevelEnum != null) {
            long maxSize = spaceLevelEnum.getMaxSize();
            if (space.getMaxSize() == null) {
                space.setMaxSize(maxSize);
            }
            long maxCount = spaceLevelEnum.getMaxCount();
            if (space.getMaxCount() == null) {
                space.setMaxCount(maxCount);
            }
        }
    }

    /**
     * 检查空间权限
     *
     * @param loginUser 当前登录用户
     * @param space   空间
     */
    @Override
    public void checkSpaceAuth(User loginUser, Space space) {
        if (!Objects.equals(loginUser.getId(), space.getUserId()) && !userService.isAdmin(loginUser)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "无权限访问");
        }
    }


}




