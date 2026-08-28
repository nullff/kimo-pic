package com.xiaokai.kimopic.service.impl;


import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.xiaokai.kimopic.api.aliyunai.api.AliYunAiApi;
import com.xiaokai.kimopic.api.aliyunai.model.CreateOutPaintingTaskRequest;
import com.xiaokai.kimopic.api.aliyunai.model.CreateOutPaintingTaskResponse;
import com.xiaokai.kimopic.exception.BusinessException;
import com.xiaokai.kimopic.exception.ErrorCode;
import com.xiaokai.kimopic.exception.ThrowUtils;
import com.xiaokai.kimopic.manager.file.CosManager;
import com.xiaokai.kimopic.manager.file.FileManager;
import com.xiaokai.kimopic.manager.upload.FilePictureUpload;
import com.xiaokai.kimopic.manager.upload.PictureUploadTemplate;
import com.xiaokai.kimopic.manager.upload.UrlPictureUpload;
import com.xiaokai.kimopic.model.dto.file.UploadPictureResult;
import com.xiaokai.kimopic.model.dto.picture.*;
import com.xiaokai.kimopic.model.entity.Picture;
import com.xiaokai.kimopic.model.entity.Space;
import com.xiaokai.kimopic.model.entity.User;
import com.xiaokai.kimopic.model.enums.PictureReviewStatusEnum;
import com.xiaokai.kimopic.model.vo.picture.PictureVO;
import com.xiaokai.kimopic.model.vo.user.UserVO;
import com.github.benmanes.caffeine.cache.Cache;
import com.xiaokai.kimopic.service.PictureService;
import com.xiaokai.kimopic.mapper.PictureMapper;
import com.xiaokai.kimopic.service.SpaceService;
import com.xiaokai.kimopic.service.UserService;
import com.xiaokai.kimopic.utils.ColorSimilarUtils;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.beans.BeanUtils;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.awt.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.stream.Collectors;

/**
* @author nullff
* @description 针对表【picture(图片)】的数据库操作Service实现
* @createDate 2026-08-11 16:15:18
*/
@Service
@Slf4j
public class PictureServiceImpl extends ServiceImpl<PictureMapper, Picture>
    implements PictureService{

    // 文件管理
    @Resource
    private FileManager fileManager;
    // 用户管理
    @Resource
    private UserService userService;

    // 文件上传
    @Resource
    private FilePictureUpload filePictureUpload;
    // 链接上传
    @Resource
    private UrlPictureUpload urlPictureUpload;

    @Resource
    private SpaceService spaceService;
    @Resource
    private CosManager cosManager;

    @Resource
    private TransactionTemplate transactionTemplate;

    // 本地缓存（Caffeine）与远程缓存（Redis），用于清理图片分页列表缓存
    @Resource
    private Cache<String, Object> caffeineCache;
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    // 线程池
    @Resource
    private ThreadPoolExecutor customExecutor;

    // 阿里云AI
    @Resource
    private AliYunAiApi aliYunAiApi;

    // 图片分页列表缓存 key 前缀（需与 PictureController 多级缓存接口的 key 保持一致）
    private static final String LIST_CACHE_KEY_PREFIX = "kimo:listPictureVOByPage:";

    // 空间配额操作锁池（按空间 id 加锁，保证并发上传/删除时配额校验与扣减的原子性）
    private static final ConcurrentHashMap<Long, Object> SPACE_LOCK_POOL = new ConcurrentHashMap<>();




    /**
     * 使用模板方法优化
     * 上传图片（支持新增与更新）
     *
     * @param inputSource         上传的图片文件或图片地址
     * @param pictureUploadRequest  上传请求（携带图片 id 时为更新，否则为新增）
     * @param loginUser             当前登录用户
     * @return 上传后的图片信息（含用户信息）
     */
    @Override
    public PictureVO uploadPicture(Object inputSource, PictureUploadRequest pictureUploadRequest, User loginUser) {
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NO_AUTH_ERROR, "请先登录");
        ThrowUtils.throwIf(inputSource == null, ErrorCode.PARAMS_ERROR, "输入源为空");
        Long spaceId = pictureUploadRequest.getSpaceId();
        // 用于判断是新增还是更新图片
        Long pictureId = null;
        if (pictureUploadRequest != null) {
            pictureId = pictureUploadRequest.getId();
        }
        // 旧图片（更新时用于计算配额增量）
        Picture oldPicture = null;

        // 如果是更新图片，需要校验图片是否存在
        if (pictureId != null) {
            oldPicture = this.getById(pictureId);
            ThrowUtils.throwIf(oldPicture == null, ErrorCode.NOT_FOUND_ERROR, "图片不存在");
//            // 仅本人或管理员可编辑
//            if (!oldPicture.getUserId().equals(loginUser.getId()) && !userService.isAdmin(loginUser)) {
//                throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
//            }
            // 校验空间是否一致
            // 没传 spaceId，则复用原有图片的 spaceId
            if (spaceId == null) {
                if (oldPicture.getSpaceId() != null) {
                    spaceId = oldPicture.getSpaceId();
                }
            } else {
                // 传了 spaceId，必须和原有图片一致
                if (ObjUtil.notEqual(spaceId, oldPicture.getSpaceId())) {
                    throw new BusinessException(ErrorCode.PARAMS_ERROR, "空间 id 不一致");
                }
            }
        }

        // 校验空间id是否存在，如果存在还要校验是否有空间权限
        // 空间权限校验

        if (spaceId != null) {
            Space space = spaceService.getById(spaceId);
            ThrowUtils.throwIf(space == null, ErrorCode.NOT_FOUND_ERROR, "空间不存在");
//            // 必须空间创建人（管理员）才能上传
//            if (!loginUser.getId().equals(space.getUserId())) {
//                throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "没有空间权限");
//            }
            // 新增时快速校验条数（避免上传后才暴露额度不足，锁内事务会做精确校验）
            if (pictureId == null && space.getTotalCount() >= space.getMaxCount()) {
                throw new BusinessException(ErrorCode.OPERATION_ERROR, "空间条数不足");
            }
        }


        // 上传图片，得到信息
        // 按照用户 id 划分目录 => 按照空间划分目录
        String uploadPathPrefix;
        if (spaceId == null) {
            uploadPathPrefix = String.format("public/%s", loginUser.getId());
        } else {
            uploadPathPrefix = String.format("space/%s", spaceId);
        }

        // 根据inputSource的类型，进行不同的上传
        PictureUploadTemplate pictureUploadTemplate = null;
        if (inputSource instanceof MultipartFile){
            pictureUploadTemplate = filePictureUpload;
        } else if (inputSource instanceof String){
            pictureUploadTemplate = urlPictureUpload;
        } else {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "输入源类型错误");
        }
        UploadPictureResult uploadPictureResult = pictureUploadTemplate.uploadPicture(inputSource, uploadPathPrefix);
        // 构造要入库的图片信息
        Picture picture = new Picture();
        picture.setUrl(uploadPictureResult.getUrl());
        picture.setThumbnailUrl(uploadPictureResult.getThumbnailUrl());
        picture.setName(uploadPictureResult.getPicName());
        if (pictureUploadRequest != null && StrUtil.isNotBlank(pictureUploadRequest.getPicName())){
            picture.setName(pictureUploadRequest.getPicName());
        }
        picture.setPicSize(uploadPictureResult.getPicSize());
        picture.setPicWidth(uploadPictureResult.getPicWidth());
        picture.setPicHeight(uploadPictureResult.getPicHeight());
        picture.setPicScale(uploadPictureResult.getPicScale());
        picture.setPicFormat(uploadPictureResult.getPicFormat());
        picture.setPicColor(uploadPictureResult.getPicColor());
        picture.setUserId(loginUser.getId());
        picture.setSpaceId(spaceId);
        // 补充审核参数
        fillReviewParams(picture, loginUser);
        // 如果 pictureId 不为空，表示更新，否则是新增
        if (pictureId != null) {
            // 如果是更新，需要补充 id 和编辑时间
            picture.setId(pictureId);
            picture.setEditTime(new Date());
        }
        // 保存图片 + 维护空间配额（锁池 + 事务，保证并发下配额校验与扣减的原子性）
        Long finalSpaceId = spaceId;
        Long finalPictureId = pictureId;
        Long finalOldPicSize = oldPicture == null ? null : oldPicture.getPicSize();
        if (finalSpaceId == null) {
            // 公共图库，无配额逻辑
            boolean result = this.saveOrUpdate(picture);
            ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR, "图片上传失败");
        } else {
            // 针对空间加锁（同一空间的并发上传/更新串行执行）
            Object lock = SPACE_LOCK_POOL.computeIfAbsent(finalSpaceId, key -> new Object());
            synchronized (lock) {
                try {
                    transactionTemplate.execute(status -> {
                        // 事务内重读空间，基于最新额度做精确校验（区分新增/更新）
                        Space space = spaceService.getById(finalSpaceId);
                        ThrowUtils.throwIf(space == null, ErrorCode.NOT_FOUND_ERROR, "空间不存在");
                        long picSize = picture.getPicSize() == null ? 0 : picture.getPicSize();
                        if (finalPictureId == null) {
                            // 新增：校验条数 + 大小
                            ThrowUtils.throwIf(space.getTotalCount() + 1 > space.getMaxCount(),
                                    ErrorCode.OPERATION_ERROR, "空间条数不足");
                            ThrowUtils.throwIf(space.getTotalSize() + picSize > space.getMaxSize(),
                                    ErrorCode.OPERATION_ERROR, "空间大小不足");
                        } else {
                            // 更新：条数不变，仅按大小增量校验
                            long oldPicSize = finalOldPicSize == null ? 0 : finalOldPicSize;
                            ThrowUtils.throwIf(space.getTotalSize() + picSize - oldPicSize > space.getMaxSize(),
                                    ErrorCode.OPERATION_ERROR, "空间大小不足");
                        }
                        // 写入图片
                        boolean result = this.saveOrUpdate(picture);
                        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR, "图片上传失败");
                        // 维护空间配额
                        if (finalPictureId == null) {
                            // 新增：条数 + 1，大小 + 新图大小
                            boolean update = spaceService.lambdaUpdate()
                                    .eq(Space::getId, finalSpaceId)
                                    .setSql("totalCount = totalCount + 1")
                                    .setSql("totalSize = totalSize + " + picSize)
                                    .update();
                            ThrowUtils.throwIf(!update, ErrorCode.OPERATION_ERROR, "额度更新失败");
                        } else {
                            // 更新：条数不变，大小按新旧差值调整
                            long delta = picSize - (finalOldPicSize == null ? 0 : finalOldPicSize);
                            if (delta != 0) {
                                boolean update = spaceService.lambdaUpdate()
                                        .eq(Space::getId, finalSpaceId)
                                        .setSql("totalSize = totalSize + " + delta)
                                        .update();
                                ThrowUtils.throwIf(!update, ErrorCode.OPERATION_ERROR, "额度更新失败");
                            }
                        }
                        return picture;
                    });
                } finally {
                    // 释放锁，防止内存泄漏
                    SPACE_LOCK_POOL.remove(finalSpaceId);
                }
            }
        }

        PictureVO pictureVO = PictureVO.objToVo(picture);
        // 获取用户信息
        UserVO userVO = userService.getUserVO(loginUser);
        pictureVO.setUser(userVO);
        return pictureVO;
    }


    /**
     * 已废弃-请改用新的上传图片方法
     * 上传图片（支持新增与更新）
     *
     * @param multipartFile         上传的图片文件
     * @param pictureUploadRequest  上传请求（携带图片 id 时为更新，否则为新增）
     * @param loginUser             当前登录用户
     * @return 上传后的图片信息（含用户信息）
     */
    @Override
    @Deprecated
    public PictureVO oldUploadPicture(MultipartFile multipartFile, PictureUploadRequest pictureUploadRequest, User loginUser) {
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NO_AUTH_ERROR);
        // 用于判断是新增还是更新图片
        Long pictureId = null;
        if (pictureUploadRequest != null) {
            pictureId = pictureUploadRequest.getId();
        }
        // 如果是更新图片，需要校验图片是否存在
        if (pictureId != null) {
            Picture oldPicture = this.getById(pictureId);
            ThrowUtils.throwIf(oldPicture == null, ErrorCode.NOT_FOUND_ERROR, "图片不存在");
            // 仅本人或管理员可编辑
            if (!oldPicture.getUserId().equals(loginUser.getId()) && !userService.isAdmin(loginUser)) {
                throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
            }
        }

        // 上传图片，得到信息
        // 按照用户 id 划分目录
        String uploadPathPrefix = String.format("public/%s", loginUser.getId());
        UploadPictureResult uploadPictureResult = fileManager.uploadPicture(multipartFile, uploadPathPrefix);
        // 构造要入库的图片信息
        Picture picture = createPicture(loginUser,pictureUploadRequest, uploadPictureResult, pictureId);
        boolean result = this.saveOrUpdate(picture);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR, "图片上传失败");
        PictureVO pictureVO = PictureVO.objToVo(picture);
        // 获取用户信息
        UserVO userVO = userService.getUserVO(loginUser);
        pictureVO.setUser(userVO);
        return pictureVO;
    }

    /**
     * 构造图片实体
     *
     * @param loginUser            当前登录用户（提供用户 id）
     * @param uploadPictureResult  上传结果（URL、尺寸、格式等）
     * @param pictureId            图片 id，不为空时表示更新（补充 id 和编辑时间），为空时表示新增
     * @return 待入库的图片实体
     */
    private  Picture createPicture(User loginUser,PictureUploadRequest pictureUploadRequest, UploadPictureResult uploadPictureResult, Long pictureId) {
        Picture picture = new Picture();
        picture.setUrl(uploadPictureResult.getUrl());
        picture.setThumbnailUrl(uploadPictureResult.getThumbnailUrl());
        picture.setName(uploadPictureResult.getPicName());
        if (pictureUploadRequest != null && StrUtil.isNotBlank(pictureUploadRequest.getPicName())){
            picture.setName(pictureUploadRequest.getPicName());
        }
        picture.setPicSize(uploadPictureResult.getPicSize());
        picture.setPicWidth(uploadPictureResult.getPicWidth());
        picture.setPicHeight(uploadPictureResult.getPicHeight());
        picture.setPicScale(uploadPictureResult.getPicScale());
        picture.setPicFormat(uploadPictureResult.getPicFormat());
        picture.setPicColor(uploadPictureResult.getPicColor());
        picture.setUserId(loginUser.getId());
        picture.setSpaceId(pictureUploadRequest.getSpaceId());
        // 补充审核参数
        fillReviewParams(picture, loginUser);
        // 如果 pictureId 不为空，表示更新，否则是新增
        if (pictureId != null) {
            // 如果是更新，需要补充 id 和编辑时间
            picture.setId(pictureId);
            picture.setEditTime(new Date());
        }
        return picture;
    }


    /**
     * 构建图片查询条件包装器
     *
     * @param pictureQueryRequest 图片查询请求（支持名称、简介、分类、标签、尺寸、格式等多条件及排序）
     * @return MyBatis-Plus 查询条件包装器，请求为空时返回空包装器
     */
    @Override
    public QueryWrapper<Picture> getQueryWrapper(PictureQueryRequest pictureQueryRequest) {
        QueryWrapper<Picture> queryWrapper = new QueryWrapper<>();
        if (pictureQueryRequest == null) {
            return queryWrapper;
        }
        // 从对象中取值
        Long id = pictureQueryRequest.getId();
        String name = pictureQueryRequest.getName();
        String introduction = pictureQueryRequest.getIntroduction();
        String category = pictureQueryRequest.getCategory();
        List<String> tags = pictureQueryRequest.getTags();
        Long picSize = pictureQueryRequest.getPicSize();
        Integer picWidth = pictureQueryRequest.getPicWidth();
        Integer picHeight = pictureQueryRequest.getPicHeight();
        Double picScale = pictureQueryRequest.getPicScale();
        String picFormat = pictureQueryRequest.getPicFormat();
        String searchText = pictureQueryRequest.getSearchText();
        Long userId = pictureQueryRequest.getUserId();
        String sortField = pictureQueryRequest.getSortField();
        String sortOrder = pictureQueryRequest.getSortOrder();
        Long reviewerId = pictureQueryRequest.getReviewerId();
        Integer reviewStatus = pictureQueryRequest.getReviewStatus();
        String reviewMessage = pictureQueryRequest.getReviewMessage();
        Long spaceId = pictureQueryRequest.getSpaceId();
        Boolean nullSpaceId = pictureQueryRequest.isNullSpaceId();
        Date startEditTime = pictureQueryRequest.getStartEditTime();
        Date endEditTime = pictureQueryRequest.getEndEditTime();

        // 从多字段中搜索
        if (StrUtil.isNotBlank(searchText)) {
            // 需要拼接查询条件
            queryWrapper.and(qw -> qw.like("name", searchText)
                    .or()
                    .like("introduction", searchText)
            );
        }
        queryWrapper.eq(ObjUtil.isNotEmpty(id), "id", id);
        queryWrapper.eq(ObjUtil.isNotEmpty(userId), "userId", userId);
        queryWrapper.like(StrUtil.isNotBlank(name), "name", name);
        queryWrapper.like(StrUtil.isNotBlank(introduction), "introduction", introduction);
        queryWrapper.like(StrUtil.isNotBlank(picFormat), "picFormat", picFormat);
        queryWrapper.eq(StrUtil.isNotBlank(category), "category", category);
        queryWrapper.eq(ObjUtil.isNotEmpty(picWidth), "picWidth", picWidth);
        queryWrapper.eq(ObjUtil.isNotEmpty(picHeight), "picHeight", picHeight);
        queryWrapper.eq(ObjUtil.isNotEmpty(reviewerId), "reviewerId", reviewerId);
        queryWrapper.eq(ObjUtil.isNotEmpty(reviewStatus), "reviewStatus", reviewStatus);
        queryWrapper.like(StrUtil.isNotBlank(reviewMessage), "reviewMessage", reviewMessage);
        queryWrapper.eq(ObjUtil.isNotEmpty(picSize), "picSize", picSize);
        queryWrapper.eq(ObjUtil.isNotEmpty(picScale), "picScale", picScale);
        queryWrapper.eq(ObjUtil.isNotEmpty(spaceId), "spaceId", spaceId);
        queryWrapper.isNull(nullSpaceId, "spaceId");
        queryWrapper.ge(ObjUtil.isNotEmpty(startEditTime), "editTime", startEditTime);
        queryWrapper.lt(ObjUtil.isNotEmpty(endEditTime), "editTime", endEditTime);

        // JSON 数组查询
        if (CollUtil.isNotEmpty(tags)) {
            for (String tag : tags) {
                queryWrapper.like("tags", "\"" + tag + "\"");
            }
        }
        // 排序
        queryWrapper.orderBy(StrUtil.isNotEmpty(sortField), sortOrder.equals("ascend"), sortField);
        return queryWrapper;
    }


    /**
     * 获取图片 VO（含关联的用户信息）
     *
     * @param picture 图片实体
     * @param request HTTP 请求
     * @return 图片 VO，已填充创建用户信息
     */
    @Override
    public PictureVO getPictureVO(Picture picture, HttpServletRequest request) {
        // 对象转封装类
        PictureVO pictureVO = PictureVO.objToVo(picture);
        // 关联查询用户信息
        Long userId = picture.getUserId();
        if (userId != null && userId > 0) {
            User user = userService.getById(userId);
            UserVO userVO = userService.getUserVO(user);
            pictureVO.setUser(userVO);
        }
        return pictureVO;
    }


    /**
     * 获取图片 VO 分页（批量填充关联的用户信息，避免 N+1 查询）
     *
     * @param picturePage 图片实体分页对象
     * @param request     HTTP 请求
     * @return 图片 VO 分页对象
     */
    @Override
    public Page<PictureVO> getPictureVOPage(Page<Picture> picturePage, HttpServletRequest request) {
        List<Picture> pictureList = picturePage.getRecords();
        Page<PictureVO> pictureVOPage = new Page<>(picturePage.getCurrent(), picturePage.getSize(), picturePage.getTotal());
        if (CollUtil.isEmpty(pictureList)) {
            return pictureVOPage;
        }
        // 对象列表 => 封装对象列表
        List<PictureVO> pictureVOList = pictureList.stream().map(PictureVO::objToVo).collect(Collectors.toList());
        // 1. 关联查询用户信息
        Set<Long> userIdSet = pictureList.stream().map(Picture::getUserId).collect(Collectors.toSet());
        Map<Long, List<User>> userIdUserListMap = userService.listByIds(userIdSet).stream()
                .collect(Collectors.groupingBy(User::getId));
        // 2. 填充信息
        pictureVOList.forEach(pictureVO -> {
            Long userId = pictureVO.getUserId();
            User user = null;
            if (userIdUserListMap.containsKey(userId)) {
                user = userIdUserListMap.get(userId).get(0);
            }
            pictureVO.setUser(userService.getUserVO(user));
        });
        pictureVOPage.setRecords(pictureVOList);
        return pictureVOPage;
    }

    /**
     * 校验图片参数（id 不能为空，url 和简介长度限制）
     *
     * @param picture 图片实体（修改时 id 必填）
     */
    @Override
    public void validPicture(Picture picture) {
        ThrowUtils.throwIf(picture == null, ErrorCode.PARAMS_ERROR);
        // 从对象中取值
        Long id = picture.getId();
        String url = picture.getUrl();
        String introduction = picture.getIntroduction();
        // 修改数据时，id 不能为空，有参数则校验
        ThrowUtils.throwIf(ObjUtil.isNull(id), ErrorCode.PARAMS_ERROR, "id 不能为空");
        if (StrUtil.isNotBlank(url)) {
            ThrowUtils.throwIf(url.length() > 1024, ErrorCode.PARAMS_ERROR, "url 过长");
        }
        if (StrUtil.isNotBlank(introduction)) {
            ThrowUtils.throwIf(introduction.length() > 800, ErrorCode.PARAMS_ERROR, "简介过长");
        }
    }

    /**
     * 图片审核
     *
     * @param pictureReviewRequest 审核请求（图片 id + 审核状态）
     * @param loginUser            当前审核人（记录审核人 id 和审核时间）
     */
    @Override
    public void doPictureReview(PictureReviewRequest pictureReviewRequest, User loginUser) {
        Long id = pictureReviewRequest.getId();
        ThrowUtils.throwIf(id == null, ErrorCode.PARAMS_ERROR, "图片 id 不能为空");
        Integer reviewStatus = pictureReviewRequest.getReviewStatus();
        ThrowUtils.throwIf(reviewStatus == null, ErrorCode.PARAMS_ERROR, "审核状态不能为空");
        PictureReviewStatusEnum pictureReviewStatusEnum = PictureReviewStatusEnum.getEnumByValue(reviewStatus);
        ThrowUtils.throwIf(pictureReviewStatusEnum == null, ErrorCode.PARAMS_ERROR, "审核状态参数错误");

        //判断是否存在
        Picture picture = getById(id);
        ThrowUtils.throwIf(picture == null, ErrorCode.PARAMS_ERROR, "图片不存在");
        // 已经是该状态，避免重复审核
        ThrowUtils.throwIf(picture.getReviewStatus().equals(reviewStatus), ErrorCode.PARAMS_ERROR, "请勿重复审核");
        // 更新审核状态
        Picture updatePicture = new Picture();
        BeanUtils.copyProperties(pictureReviewRequest, updatePicture);
        updatePicture.setReviewerId(loginUser.getId());
        updatePicture.setReviewTime(new Date());
        boolean result = updateById(updatePicture);
        ThrowUtils.throwIf(!result, ErrorCode.SYSTEM_ERROR, "审核失败");
    }

    /**
     * 填充图片审核参数
     *
     * @param picture   图片实体（待填充审核状态等字段）
     * @param loginUser 当前操作人（管理员自动过审，普通用户置为待审核）
     */
    @Override
    public void fillReviewParams(Picture picture, User loginUser) {
        if (userService.isAdmin(loginUser)) {
            // 管理员自动过审
            picture.setReviewStatus(PictureReviewStatusEnum.PASS.getValue());
            picture.setReviewerId(loginUser.getId());
            picture.setReviewMessage("管理员自动过审");
            picture.setReviewTime(new Date());
        } else {
            // 非管理员，创建或编辑都要改为待审核
            picture.setReviewStatus(PictureReviewStatusEnum.REVIEWING.getValue());
        }
    }

    @Override
    public int uploadPictureByBatch(PictureUploadByBatchRequest pictureUploadByBatchRequest, User loginUser) {
        String searchText = pictureUploadByBatchRequest.getSearchText();
        ThrowUtils.throwIf(StrUtil.isBlank(searchText), ErrorCode.PARAMS_ERROR, "搜索内容不能为空");
        // 格式化数量
        Integer count = pictureUploadByBatchRequest.getCount();
        count = (count == null || count <= 0) ? 10 : count;
        ThrowUtils.throwIf(count > 30, ErrorCode.PARAMS_ERROR, "最多 30 条");
        // 名称前缀，未指定时默认使用搜索词
        String namePrefix = pictureUploadByBatchRequest.getNamePrefix();
        if (StrUtil.isBlank(namePrefix)) {
            namePrefix = searchText;
        }
        // 要抓取的地址
        String fetchUrl = String.format("https://cn.bing.com/images/async?q=%s&mmasync=1&qft=+filterui:imagesize-wallpaper", searchText);
        Document document;
        try {
            document = Jsoup.connect(fetchUrl).get();
        } catch (IOException e) {
            log.error("获取页面失败", e);
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "获取页面失败");
        }
        // 每个搜索结果对应一个 a.iusc 元素，其 m 属性为 JSON，包含原图地址 murl 与缩略图地址 turl
        Elements resultList = document.select("a.iusc");
        if (ObjUtil.isNull(resultList) || resultList.isEmpty()) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "获取元素失败");
        }
        int uploadCount = 0;
        for (Element result : resultList) {
            // 优先使用原图地址（murl），保证图片质量
            String fileUrl = parseMurl(result);
            // 拿不到原图时，回退使用缩略图地址
            if (StrUtil.isBlank(fileUrl)) {
                Element imgElement = result.selectFirst("img.mimg");
                if (imgElement != null) {
                    fileUrl = imgElement.attr("src");
                    // 处理缩略图地址，去除查询参数，防止出现转义问题
                    int questionMarkIndex = fileUrl.indexOf("?");
                    if (questionMarkIndex > -1) {
                        fileUrl = fileUrl.substring(0, questionMarkIndex);
                    }
                }
            }
            if (StrUtil.isBlank(fileUrl)) {
                log.info("当前链接为空，已跳过: {}", fileUrl);
                continue;
            }
            // 上传图片
            PictureUploadRequest pictureUploadRequest = new PictureUploadRequest();
            pictureUploadRequest.setPicName(namePrefix + "_" + (uploadCount + 1));
            try {
                PictureVO pictureVO = this.uploadPicture(fileUrl, pictureUploadRequest, loginUser);
                log.info("图片上传成功, id = {}", pictureVO.getId());
                uploadCount++;
            } catch (Exception e) {
                log.error("图片上传失败", e);
                continue;
            }
            if (uploadCount >= count) {
                break;
            }
        }
        return uploadCount;
    }

    /**
     * 从搜索结果元素中解析原图地址（m 属性 JSON 中的 murl）
     *
     * @param result 搜索结果元素（a.iusc）
     * @return 原图地址，解析失败返回 null
     */
    private String parseMurl(Element result) {
        String m = result.attr("m");
        if (StrUtil.isBlank(m)) {
            return null;
        }
        try {
            JSONObject mObj = JSONUtil.parseObj(m);
            return mObj.getStr("murl");
        } catch (Exception e) {
            log.warn("解析图片元数据失败，回退使用缩略图地址: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 校验图片权限
     *
     * @param loginUser 当前用户
     * @param picture   图片
     */
    @Override
    @Deprecated
    public void checkPictureAuth(User loginUser, Picture picture) {
        Long spaceId = picture.getSpaceId();
        if (spaceId == null) {
            // 公共图库，仅本人或管理员可操作
            if (!picture.getUserId().equals(loginUser.getId()) && !userService.isAdmin(loginUser)) {
                throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
            }
        } else {
            // 私有空间，仅空间管理员可操作
            if (!picture.getUserId().equals(loginUser.getId())) {
                throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
            }
        }
    }

    /**
     * 删除图片
     *
     * @param pictureId 图片 id
     * @param loginUser 登录用户
     */
    @Override
    public void deletePicture(long pictureId, User loginUser) {
        ThrowUtils.throwIf(pictureId <= 0, ErrorCode.PARAMS_ERROR);
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NO_AUTH_ERROR);
        // 判断是否存在
        Picture oldPicture = this.getById(pictureId);
        ThrowUtils.throwIf(oldPicture == null, ErrorCode.NOT_FOUND_ERROR);
//        // 校验权限
//        checkPictureAuth(loginUser, oldPicture);
        // 删除图片 + 扣减空间配额（同一事务；锁池保证与上传的配额操作串行）
        Long spaceId = oldPicture.getSpaceId();
        if (spaceId == null) {
            // 公共图库，无配额逻辑
            boolean result = this.removeById(pictureId);
            ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
        } else {
            Object lock = SPACE_LOCK_POOL.computeIfAbsent(spaceId, key -> new Object());
            synchronized (lock) {
                try {
                    transactionTemplate.execute(status -> {
                        boolean result = this.removeById(pictureId);
                        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
                        long picSize = oldPicture.getPicSize() == null ? 0 : oldPicture.getPicSize();
                        boolean update = spaceService.lambdaUpdate()
                                .eq(Space::getId, spaceId)
                                .setSql("totalCount = totalCount - 1")
                                .setSql("totalSize = totalSize - " + picSize)
                                .update();
                        ThrowUtils.throwIf(!update, ErrorCode.OPERATION_ERROR, "额度更新失败");
                        return true;
                    });
                } finally {
                    // 释放锁，防止内存泄漏
                    SPACE_LOCK_POOL.remove(spaceId);
                }
            }
        }
        // 异步清理文件
        cosManager.deleteObject(oldPicture.getUrl());
    }

    /**
     * 编辑图片
     *
     * @param pictureEditRequest 图片编辑请求
     * @param loginUser          登录用户
     */
    @Override
    public void editPicture(PictureEditRequest pictureEditRequest, User loginUser) {
        // 在此处将实体类和 DTO 进行转换
        Picture picture = new Picture();
        BeanUtils.copyProperties(pictureEditRequest, picture);
        // 注意将 list 转为 string
        picture.setTags(JSONUtil.toJsonStr(pictureEditRequest.getTags()));
        // 设置编辑时间
        picture.setEditTime(new Date());
        // 数据校验
        this.validPicture(picture);
        // 判断是否存在
        long id = pictureEditRequest.getId();
        Picture oldPicture = this.getById(id);
        ThrowUtils.throwIf(oldPicture == null, ErrorCode.NOT_FOUND_ERROR);
//        // 校验权限
//        checkPictureAuth(loginUser, oldPicture);
        // 补充审核参数
        this.fillReviewParams(picture, loginUser);
        // 操作数据库
        boolean result = this.updateById(picture);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
    }

    /**
     * 刷新图片分页列表缓存（清除 Caffeine 与 Redis 中 kimo:listPictureVOByPage:* 缓存）
     * 下次用户访问时重新查询数据库并生成缓存
     *
     * @return 统计结果：caffeine 删除数 / redis 删除数
     */
    @Override
    public Map<String, Long> refreshPictureListCache() {
        Map<String, Long> resultMap = new HashMap<>();
        // 1. 清理 Caffeine 本地缓存（按 key 前缀匹配）
        Set<String> localKeys = caffeineCache.asMap().keySet().stream()
                .filter(key -> StrUtil.startWith(key, LIST_CACHE_KEY_PREFIX))
                .collect(Collectors.toSet());
        if (CollUtil.isNotEmpty(localKeys)) {
            caffeineCache.invalidateAll(localKeys);
        }
        resultMap.put("caffeineDeletedCount", (long) localKeys.size());

        // 2. 清理 Redis 缓存（SCAN 匹配前缀，避免 KEYS 命令阻塞）
        Set<String> redisKeys = stringRedisTemplate.execute((RedisCallback<Set<String>>) connection -> {
            Set<String> keys = new HashSet<>();
            try (Cursor<byte[]> cursor = connection.scan(ScanOptions.scanOptions()
                    .match(LIST_CACHE_KEY_PREFIX + "*")
                    .count(1000)
                    .build())) {
                while (cursor.hasNext()) {
                    keys.add(new String(cursor.next(), StandardCharsets.UTF_8));
                }
            }
            return keys;
        });
        if (CollUtil.isNotEmpty(redisKeys)) {
            stringRedisTemplate.delete(redisKeys);
        }
        resultMap.put("redisDeletedCount", redisKeys == null ? 0L : (long) redisKeys.size());
        return resultMap;
    }

    /**
     * 修复图片主色调（仅管理员）
     * 对 picColor 为空的图片，复用现有 URL 上传流程重新上传更新，补充主色调信息，并同步空间配额
     * 单张图片失败不影响整体，最后按空间累计 picSize 差值调整配额
     *
     * @param loginUser 当前操作人（仅管理员）
     * @return 统计结果：总图片数 / 成功数 / 失败数
     */
    @Override
    public Map<String, Long> repairEmptyPicColor(User loginUser) {
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NO_AUTH_ERROR);
        // 仅管理员可操作（接口层已校验，此处兜底）
        if (!userService.isAdmin(loginUser)) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "仅管理员可操作");
        }
        // 查询 picColor 为空（null 或空串）的图片
        List<Picture> pictureList = this.lambdaQuery()
                .and(wrapper -> wrapper.isNull(Picture::getPicColor).or().eq(Picture::getPicColor, ""))
                .list();
        long successCount = 0;
        long failCount = 0;
        // 按空间累计修复前后 picSize 差值，用于同步空间配额
        Map<Long, Long> spaceIdDeltaMap = new HashMap<>();
        for (Picture picture : pictureList) {
            Long pictureId = picture.getId();
            String oldUrl = picture.getUrl();
            Long oldSpaceId = picture.getSpaceId();
            long oldPicSize = picture.getPicSize() == null ? 0 : picture.getPicSize();
            try {
                // 复用现有上传流程：以图片地址为输入源重新上传（生成新的压缩图/缩略图，附带主色调）
                String uploadPathPrefix = oldSpaceId == null
                        ? String.format("public/%s", picture.getUserId())
                        : String.format("space/%s", oldSpaceId);
                UploadPictureResult uploadPictureResult = urlPictureUpload.uploadPicture(oldUrl, uploadPathPrefix);
                if (StrUtil.isBlank(uploadPictureResult.getPicColor())) {
                    log.warn("图片重新上传后仍未获取到主色调, pictureId = {}", pictureId);
                }
                // 更新图片记录（仅更新图片属性，保留名称/简介/审核状态等）
                Picture updatePicture = new Picture();
                updatePicture.setId(pictureId);
                updatePicture.setUrl(uploadPictureResult.getUrl());
                updatePicture.setThumbnailUrl(uploadPictureResult.getThumbnailUrl());
                updatePicture.setPicSize(uploadPictureResult.getPicSize());
                updatePicture.setPicWidth(uploadPictureResult.getPicWidth());
                updatePicture.setPicHeight(uploadPictureResult.getPicHeight());
                updatePicture.setPicScale(uploadPictureResult.getPicScale());
                updatePicture.setPicFormat(uploadPictureResult.getPicFormat());
                updatePicture.setPicColor(uploadPictureResult.getPicColor());
                updatePicture.setEditTime(new Date());
                boolean update = this.updateById(updatePicture);
                ThrowUtils.throwIf(!update, ErrorCode.OPERATION_ERROR, "更新图片失败");
                // 同步空间配额差值（公共图库无配额）
                if (oldSpaceId != null) {
                    long newPicSize = uploadPictureResult.getPicSize() == null ? 0 : uploadPictureResult.getPicSize();
                    spaceIdDeltaMap.merge(oldSpaceId, newPicSize - oldPicSize, Long::sum);
                }
                // 异步清理旧图片文件（原图/压缩图/缩略图）
                cosManager.deletePictureObjects(oldUrl);
                successCount++;
            } catch (Exception e) {
                failCount++;
                log.error("修复图片主色调失败, pictureId = {}", pictureId, e);
            }
        }
        // 同步空间配额（锁池 + 事务，按空间累计 picSize 差值）
        adjustSpaceSize(spaceIdDeltaMap);
        Map<String, Long> resultMap = new HashMap<>();
        resultMap.put("totalCount", (long) pictureList.size());
        resultMap.put("successCount", successCount);
        resultMap.put("failCount", failCount);
        return resultMap;
    }

    /**
     * 按空间累计 picSize 差值调整配额 totalSize（锁池 + 事务）
     *
     * @param spaceIdDeltaMap 空间 id -> picSize 差值
     */
    private void adjustSpaceSize(Map<Long, Long> spaceIdDeltaMap) {
        for (Map.Entry<Long, Long> entry : spaceIdDeltaMap.entrySet()) {
            Long spaceId = entry.getKey();
            long delta = entry.getValue();
            if (delta == 0) {
                continue;
            }
            Object lock = SPACE_LOCK_POOL.computeIfAbsent(spaceId, key -> new Object());
            synchronized (lock) {
                try {
                    transactionTemplate.execute(status -> {
                        boolean update = spaceService.lambdaUpdate()
                                .eq(Space::getId, spaceId)
                                .setSql("totalSize = totalSize + " + delta)
                                .update();
                        ThrowUtils.throwIf(!update, ErrorCode.OPERATION_ERROR, "额度更新失败");
                        return true;
                    });
                } finally {
                    // 释放锁，防止内存泄漏
                    SPACE_LOCK_POOL.remove(spaceId);
                }
            }
        }
    }



    @Override
    public List<PictureVO> searchPictureByColor(Long spaceId, String picColor, User loginUser) {
        // 1. 校验参数
        ThrowUtils.throwIf(spaceId == null || StrUtil.isBlank(picColor), ErrorCode.PARAMS_ERROR);
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NO_AUTH_ERROR);
        // 2. 校验空间权限
        Space space = spaceService.getById(spaceId);
        ThrowUtils.throwIf(space == null, ErrorCode.NOT_FOUND_ERROR, "空间不存在");
        if (!loginUser.getId().equals(space.getUserId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "没有空间访问权限");
        }
        // 3. 查询该空间下所有图片（必须有主色调）
        List<Picture> pictureList = this.lambdaQuery()
                .eq(Picture::getSpaceId, spaceId)
                .isNotNull(Picture::getPicColor)
                .list();
        // 如果没有图片，直接返回空列表
        if (CollUtil.isEmpty(pictureList)) {
            return Collections.emptyList();
        }
        // 将目标颜色转为 Color 对象
        Color targetColor = Color.decode(picColor);
        // 4. 计算相似度并排序
        List<Picture> sortedPictures = pictureList.stream()
                .sorted(Comparator.comparingDouble(picture -> {
                    // 提取图片主色调
                    String hexColor = picture.getPicColor();
                    // 没有主色调的图片放到最后
                    if (StrUtil.isBlank(hexColor)) {
                        return Double.MAX_VALUE;
                    }
                    Color pictureColor = Color.decode(hexColor);
                    // 越大越相似
                    return -ColorSimilarUtils.calculateSimilarity(targetColor, pictureColor);
                }))
                // 取前 20 个
                .limit(20)
                .collect(Collectors.toList());

        // 转换为 PictureVO
        return sortedPictures.stream()
                .map(PictureVO::objToVo)
                .collect(Collectors.toList());
    }



    /**
     * 批量编辑图片（分类、标签）
     *
     * @param pictureEditByBatchRequest 编辑请求
     * @param loginUser 当前用户
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void editPictureByBatch(PictureEditByBatchRequest pictureEditByBatchRequest, User loginUser) {
        List<Long> pictureIdList = pictureEditByBatchRequest.getPictureIdList();
        Long spaceId = pictureEditByBatchRequest.getSpaceId();
        String category = pictureEditByBatchRequest.getCategory();
        List<String> tags = pictureEditByBatchRequest.getTags();

        // 1. 校验参数
        ThrowUtils.throwIf(spaceId == null || CollUtil.isEmpty(pictureIdList), ErrorCode.PARAMS_ERROR);
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NO_AUTH_ERROR);
        // 2. 校验空间权限
        Space space = spaceService.getById(spaceId);
        ThrowUtils.throwIf(space == null, ErrorCode.NOT_FOUND_ERROR, "空间不存在");
        if (!loginUser.getId().equals(space.getUserId())) {
            throw new BusinessException(ErrorCode.NO_AUTH_ERROR, "没有空间访问权限");
        }

        // 3. 查询指定图片，仅选择需要的字段
        List<Picture> pictureList = this.lambdaQuery()
                .select(Picture::getId, Picture::getSpaceId)
                .eq(Picture::getSpaceId, spaceId)
                .in(Picture::getId, pictureIdList)
                .list();

        if (pictureList.isEmpty()) {
            return;
        }

        // 4. 批量重命名（替换 {序号} 动态变量，未传 nameRule 时跳过）
        String nameRule = pictureEditByBatchRequest.getNameRule();
        fillPictureWithNameRule(pictureList, nameRule);

        // 5. 分批异步更新分类、标签和名称（避免长事务，每批 100 条提交到线程池处理）
        int batchSize = 100;
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (int i = 0; i < pictureList.size(); i += batchSize) {
            List<Picture> batch = pictureList.subList(i, Math.min(i + batchSize, pictureList.size()));
            // 异步处理每批数据
            CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                batch.forEach(picture -> {
                    if (StrUtil.isNotBlank(category)) {
                        picture.setCategory(category);
                    }
                    if (CollUtil.isNotEmpty(tags)) {
                        picture.setTags(JSONUtil.toJsonStr(tags));
                    }
                });
                boolean result = this.updateBatchById(batch);
                if (!result) {
                    throw new BusinessException(ErrorCode.OPERATION_ERROR, "批量更新图片失败");
                }
            }, customExecutor);
            futures.add(future);
        }

        // 6. 等待所有批次任务完成
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
    }

    /**
     * 填充图片名称（支持 {序号} 动态变量，按列表顺序从 1 递增）
     */
    private void fillPictureWithNameRule(List<Picture> pictureList, String nameRule) {
        if (CollUtil.isEmpty(pictureList) || StrUtil.isBlank(nameRule)) {
            return;
        }
        long count = 1;
        try {
            for (Picture picture : pictureList) {
                String pictureName = nameRule.replaceAll("\\{序号}", String.valueOf(count++));
                picture.setName(pictureName);
            }
        } catch (Exception e) {
            log.error("名称解析错误", e);
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "名称解析错误");
        }
    }


    /**
     * 创建图片AI扩图任务
     *
     * @param createPictureOutPaintingTaskRequest 创建图片扩图任务请求
     * @param loginUser 登录用户
     * @return 创建图片扩图任务响应
     */
    @Override
    public CreateOutPaintingTaskResponse createPictureOutPaintingTask(CreatePictureOutPaintingTaskRequest createPictureOutPaintingTaskRequest, User loginUser) {
        // 获取图片信息
        Long pictureId = createPictureOutPaintingTaskRequest.getPictureId();
        Picture picture = Optional.ofNullable(this.getById(pictureId))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND_ERROR));
//        // 权限校验
//        checkPictureAuth(loginUser, picture);
        // 校验扩图参数：必须指定至少一个方向的扩展（offset > 0 或 scale > 1.0），否则阿里云会拒绝任务
        CreateOutPaintingTaskRequest.Parameters parameters = createPictureOutPaintingTaskRequest.getParameters();
        boolean hasPixelExtension = parameters != null
                && (isPositive(parameters.getTopOffset())
                || isPositive(parameters.getBottomOffset())
                || isPositive(parameters.getLeftOffset())
                || isPositive(parameters.getRightOffset())
                || isGreaterThanOne(parameters.getXScale())
                || isGreaterThanOne(parameters.getYScale()));
        if (!hasPixelExtension) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "扩图参数不能为空，至少需要在一个方向上扩展像素（offset > 0 或 scale > 1）");
        }

        // 构造请求参数
        CreateOutPaintingTaskRequest taskRequest = new CreateOutPaintingTaskRequest();
        CreateOutPaintingTaskRequest.Input input = new CreateOutPaintingTaskRequest.Input();
        input.setImageUrl(picture.getUrl());
        taskRequest.setInput(input);
        BeanUtil.copyProperties(createPictureOutPaintingTaskRequest, taskRequest);
        // 创建任务
        return aliYunAiApi.createOutPaintingTask(taskRequest);
    }

    /**
     * 判断参数是否为正数
     */
    private boolean isPositive(Integer value) {
        return value != null && value > 0;
    }

    /**
     * 判断参数是否大于 1
     */
    private boolean isGreaterThanOne(Float value) {
        return value != null && value > 1.0f;
    }


}




