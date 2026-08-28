package com.xiaokai.kimopic.model.vo.picture;


import cn.hutool.json.JSONUtil;
import com.xiaokai.kimopic.model.entity.Picture;
import com.xiaokai.kimopic.model.vo.user.UserVO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.springframework.beans.BeanUtils;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Schema(description = "图片视图对象")
@Data
public class PictureVO implements Serializable {

    /**
     * id
     */
    @Schema(description = "图片 id")
    private Long id;

    /**
     * 图片 url
     */
    @Schema(description = "图片访问地址")
    private String url;

    /**
     * 缩略图 url
     */
    @Schema(description = "缩略图访问地址")
    private String thumbnailUrl;

    /**
     * 图片名称
     */
    @Schema(description = "图片名称")
    private String name;

    /**
     * 简介
     */
    @Schema(description = "图片简介")
    private String introduction;

    /**
     * 标签
     */
    @Schema(description = "图片标签列表")
    private List<String> tags;

    /**
     * 分类
     */
    @Schema(description = "图片分类")
    private String category;

    /**
     * 文件体积
     */
    @Schema(description = "文件体积（字节）")
    private Long picSize;

    /**
     * 图片宽度
     */
    @Schema(description = "图片宽度")
    private Integer picWidth;

    /**
     * 图片高度
     */
    @Schema(description = "图片高度")
    private Integer picHeight;

    /**
     * 图片比例
     */
    @Schema(description = "图片宽高比")
    private Double picScale;

    /**
     * 图片格式
     */
    @Schema(description = "图片格式", example = "jpg")
    private String picFormat;

    /**
     * 图片主色调
     */
    @Schema(description = "图片主色调")
    private String picColor;

    /**
     * 用户 id
     */
    @Schema(description = "创建用户 id")
    private Long userId;

    /**
     * 空间 id
     */
    @Schema(description = "空间 id")
    private Long spaceId;

    /**
     * 创建时间
     */
    @Schema(description = "创建时间")
    private Date createTime;

    /**
     * 编辑时间
     */
    @Schema(description = "编辑时间")
    private Date editTime;

    /**
     * 更新时间
     */
    @Schema(description = "更新时间")
    private Date updateTime;

    /**
     * 创建用户信息
     */
    @Schema(description = "创建用户信息")
    private UserVO user;

    /**
     * 权限列表
     */
    @Schema(description = "权限列表")
    private List<String> permissionList = new ArrayList<>();


    private static final long serialVersionUID = 1L;

    /**
     * 封装类转对象
     */
    public static Picture voToObj(PictureVO pictureVO) {
        if (pictureVO == null) {
            return null;
        }
        Picture picture = new Picture();
        BeanUtils.copyProperties(pictureVO, picture);
        // 类型不同，需要转换
        picture.setTags(JSONUtil.toJsonStr(pictureVO.getTags()));
        return picture;
    }

    /**
     * 对象转封装类
     */
    public static PictureVO objToVo(Picture picture) {
        if (picture == null) {
            return null;
        }
        PictureVO pictureVO = new PictureVO();
        BeanUtils.copyProperties(picture, pictureVO);
        // 类型不同，需要转换
        pictureVO.setTags(JSONUtil.toList(picture.getTags(), String.class));
        return pictureVO;
    }
}
