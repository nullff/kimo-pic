package com.xiaokai.kimopic.model.entity;

import com.baomidou.mybatisplus.annotation.*;
import io.swagger.v3.oas.annotations.media.Schema;

import java.io.Serializable;
import java.util.Date;
import lombok.Data;

/**
 * 图片
 * @TableName picture
 */
@Schema(description = "图片实体")
@TableName(value ="picture")
@Data
public class Picture implements Serializable {
    /**
     * id
     */
    @Schema(description = "图片 id")
    @TableId(type = IdType.ASSIGN_ID)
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
     * 分类
     */
    @Schema(description = "图片分类")
    private String category;

    /**
     * 标签（JSON 数组）
     */
    @Schema(description = "标签（JSON 数组字符串）")
    private String tags;

    /**
     * 图片体积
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
     * 图片宽高比例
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
     * 创建用户 id
     */
    @Schema(description = "创建用户 id")
    private Long userId;

    /**
     * 空间 id,为 null 表示默认公共空间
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
     * 状态：0-待审核; 1-通过; 2-拒绝
     */
    @Schema(description = "审核状态：0-待审核; 1-通过; 2-拒绝")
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
     * 审核时间
     */
    @Schema(description = "审核时间")
    private Date reviewTime;


    /**
     * 是否删除
     */
    @Schema(hidden = true)
    @TableLogic
    private Integer isDelete;

    @TableField(exist = false)
    private static final long serialVersionUID = 1L;

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(getClass().getSimpleName());
        sb.append(" [");
        sb.append("Hash = ").append(hashCode());
        sb.append(", id=").append(id);
        sb.append(", url=").append(url);
        sb.append(", name=").append(name);
        sb.append(", introduction=").append(introduction);
        sb.append(", category=").append(category);
        sb.append(", tags=").append(tags);
        sb.append(", picSize=").append(picSize);
        sb.append(", picWidth=").append(picWidth);
        sb.append(", picHeight=").append(picHeight);
        sb.append(", picScale=").append(picScale);
        sb.append(", picFormat=").append(picFormat);
        sb.append(", picColor=").append(picColor);
        sb.append(", userId=").append(userId);
        sb.append(", spaceId=").append(spaceId);
        sb.append(", createTime=").append(createTime);
        sb.append(", editTime=").append(editTime);
        sb.append(", updateTime=").append(updateTime);
        sb.append(", reviewStatus=").append(reviewStatus);
        sb.append(", reviewMessage=").append(reviewMessage);
        sb.append(", reviewerId=").append(reviewerId);
        sb.append(", reviewTime=").append(reviewTime);
        sb.append(", isDelete=").append(isDelete);
        sb.append(", serialVersionUID=").append(serialVersionUID);
        sb.append("]");
        return sb.toString();
    }
}