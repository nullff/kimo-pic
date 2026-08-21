package com.xiaokai.kimopic.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.spring.service.IService;
import com.xiaokai.kimopic.model.dto.spaceuser.SpaceUserAddRequest;
import com.xiaokai.kimopic.model.dto.spaceuser.SpaceUserQueryRequest;
import com.xiaokai.kimopic.model.entity.SpaceUser;
import com.xiaokai.kimopic.model.vo.spaceuser.SpaceUserVO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;


/**
* @author nullff
* @description 针对表【space_user(空间用户关联)】的数据库操作Service
* @createDate 2026-08-22 00:23:58
*/
public interface SpaceUserService extends IService<SpaceUser> {

    long addSpaceUser(SpaceUserAddRequest spaceUserAddRequest);

    void validSpaceUser(SpaceUser spaceUser, boolean add);

    QueryWrapper<SpaceUser> getQueryWrapper(SpaceUserQueryRequest spaceUserQueryRequest);

    SpaceUserVO getSpaceUserVO(SpaceUser spaceUser, HttpServletRequest request);

    List<SpaceUserVO> getSpaceUserVOList(List<SpaceUser> spaceUserList);
}
