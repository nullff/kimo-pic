package com.xiaokai.kimopic.model.entity;

import com.baomidou.mybatisplus.annotation.*;

import java.io.Serializable;
import java.util.Date;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 空间
 * @TableName space
 */
@TableName(value ="space")
@Data
public class Space implements Serializable {
    /**
     * id
     */
    @TableId(type = IdType.ASSIGN_ID)
    @Schema(description = "空间id")
    private Long id;

    /**
     * 空间名称
     */
    @Schema(description = "空间名称")
    private String spaceName;

    /**
     * 空间级别：0-普通版 1-专业版 2-旗舰版
     */
    @Schema(description = "空间级别：0-普通版 1-专业版 2-旗舰版")
    private Integer spaceLevel;

    /**
     * 空间图片的最大总大小
     */
    @Schema(description = "空间图片的最大总大小")
    private Long maxSize;

    /**
     * 空间图片的最大数量
     */
    @Schema(description = "空间图片的最大数量")
    private Long maxCount;


    /**
     * 当前空间下图片的总大小
     */
    @Schema(description = "当前空间下图片的总大小")
    private Long totalSize;


    /**
     * 当前空间下的图片数量
     */
    @Schema(description = "当前空间下的图片数量")

    private Long totalCount;

    /**
     * 创建用户 id
     */
    @Schema(description = "创建用户 id")
    private Long userId;

    /**
     * 空间类型：0-私有 1-团队
     */
    @Schema(description = "空间类型：0-私有 1-团队")
    private Integer spaceType;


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
     * 是否删除
     */
    @TableLogic
    @Schema(hidden = true)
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
        sb.append(", spaceName=").append(spaceName);
        sb.append(", spaceLevel=").append(spaceLevel);
        sb.append(", maxSize=").append(maxSize);
        sb.append(", maxCount=").append(maxCount);
        sb.append(", totalSize=").append(totalSize);
        sb.append(", totalCount=").append(totalCount);
        sb.append(", userId=").append(userId);
        sb.append(", spaceType=").append(spaceType);
        sb.append(", createTime=").append(createTime);
        sb.append(", editTime=").append(editTime);
        sb.append(", updateTime=").append(updateTime);
        sb.append(", isDelete=").append(isDelete);
        sb.append(", serialVersionUID=").append(serialVersionUID);
        sb.append("]");
        return sb.toString();
    }
}