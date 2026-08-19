package com.xiaokai.kimopic.service;


import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.xiaokai.kimopic.model.dto.space.SpaceAddRequest;
import com.xiaokai.kimopic.model.dto.space.SpaceQueryRequest;
import com.xiaokai.kimopic.model.entity.Space;
import com.xiaokai.kimopic.model.entity.User;
import com.xiaokai.kimopic.model.vo.space.SpaceVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Map;

/**
* @author nullff
* @description 针对表【space(空间)】的数据库操作Service
* @createDate 2026-08-16 22:38:47
*/
public interface SpaceService extends IService<Space> {

    /**
     * 创建空间
     *
     * @param spaceAddRequest 空间创建请求（名称 + 级别）
     * @param loginUser       当前登录用户
     * @return 新空间 id
     */
    long createSpace(SpaceAddRequest spaceAddRequest, User loginUser);

    long oldCreateSpace(SpaceAddRequest spaceAddRequest, User loginUser);

    /**
     * 获取查询条件
     *
     * @param spaceQueryRequest 空间查询请求
     * @return MyBatis-Plus 查询条件包装器
     */
    QueryWrapper<Space> getQueryWrapper(SpaceQueryRequest spaceQueryRequest);

    /**
     * 获取空间 VO（含创建用户信息）
     *
     * @param space   空间实体
     * @param request HTTP 请求
     * @return 空间 VO
     */
    SpaceVO getSpaceVO(Space space, HttpServletRequest request);

    /**
     * 获取空间 VO 分页
     *
     * @param spacePage 空间实体分页对象
     * @param request   HTTP 请求
     * @return 空间 VO 分页对象
     */
    Page<SpaceVO> getSpaceVOPage(Page<Space> spacePage, HttpServletRequest request);

    /**
     * 删除空间（级联删除空间下所有图片，并异步清理 COS 文件）
     *
     * @param spaceId   空间 id
     * @param loginUser 当前登录用户
     */
    void deleteSpace(long spaceId, User loginUser);

    /**
     * 为所有未创建私人空间的用户批量创建空间（兼容空间功能上线前的存量用户）
     *
     * @param loginUser 当前操作人（仅管理员）
     * @return 统计结果：用户总数 / 未创建空间用户数 / 成功创建数
     */
    Map<String, Long> batchCreateSpaceForAllUsers(User loginUser);

    void validSpace(Space space, boolean add);

    void fillSpaceBySpaceLevel(Space space);

    void checkSpaceAuth(User loginUser, Space space);
}
