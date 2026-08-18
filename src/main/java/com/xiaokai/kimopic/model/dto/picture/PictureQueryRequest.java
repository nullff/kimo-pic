package com.xiaokai.kimopic.model.dto.picture;

import com.xiaokai.kimopic.common.PageRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

@Schema(description = "图片查询请求")
@EqualsAndHashCode(callSuper = true)
@Data
public class PictureQueryRequest extends PageRequest implements Serializable {

    /**
     * id
     */
    @Schema(description = "图片 id")
    private Long id;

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
     * 分类
     */
    @Schema(description = "图片分类")
    private String category;

    /**
     * 标签
     */
    @Schema(description = "图片标签列表")
    private List<String> tags;

    /**
     * 文件体积
     */
    @Schema(description = "文件体积")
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
    @Schema(description = "图片格式", example = "jpeg")
    private String picFormat;

    /**
     * 搜索词（同时搜名称、简介等）
     */
    @Schema(description = "搜索词（同时匹配名称、简介）")
    private String searchText;

    /**
     * 用户 id
     */
    @Schema(description = "创建用户 id")
    private Long userId;

    /**
     * 状态：0-待审核; 1-通过; 2-拒绝
     */
    @Schema(description = "图片状态：0-待审核; 1-通过; 2-拒绝")
    private Integer reviewStatus;

    /**
     * 审核信息
     */
    @Schema(description = "审核信息")
    private String reviewMessage;

    /**
     * 审核人 id
     */
    @Schema(description = "审核人 id")
    private Long reviewerId;

    /**
     * 空间 id
     */
    @Schema(description = "空间 id")
    private Long spaceId;

    /**
     * 是否只查询 spaceId 为 null 的数据
     */
    @Schema(description = "是否只查询 spaceId 为 null 的数据")
    private boolean nullSpaceId;

    /**
     * 开始编辑时间
     */
    @Schema(description = "开始编辑时间")
    private Date startEditTime;

    /**
     * 结束编辑时间
     */
    @Schema(description = "结束编辑时间")
    private Date endEditTime;




    private static final long serialVersionUID = 1L;
}
