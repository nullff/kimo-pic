package com.xiaokai.kimopic.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Date;
import lombok.Data;

/**
 * 用户
 * @TableName user
 */
@Schema(description = "用户实体")
@TableName(value ="user")
@Data
public class User {
    /**
     * id
     */
    @Schema(description = "用户 id")
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 账号
     */
    @Schema(description = "用户账号")
    private String userAccount;

    /**
     * 密码
     */
    @Schema(hidden = true)
    private String userPassword;

    /**
     * 用户昵称
     */
    @Schema(description = "用户昵称")
    private String userName;

    /**
     * 用户头像
     */
    @Schema(description = "用户头像 URL")
    private String userAvatar;

    /**
     * 用户简介
     */
    @Schema(description = "用户简介")
    private String userProfile;

    /**
     * 用户角色：user/admin/vip
     */
    @Schema(description = "用户角色", example = "user")
    private String userRole;

    /**
     * 会员过期时间
     */
    @Schema(description = "会员过期时间")
    private Date vipExpireTime;

    /**
     * 会员兑换码
     */
    @Schema(description = "会员兑换码")
    private String vipCode;

    /**
     * 会员编号
     */
    @Schema(description = "会员编号")
    private Long vipNumber;

    /**
     * 分享码
     */
    @Schema(description = "分享码")
    private String shareCode;

    /**
     * 邀请用户 id
     */
    @Schema(description = "邀请用户 id")
    private Long inviteUser;

    /**
     * 编辑时间
     */
    @Schema(description = "编辑时间")
    private Date editTime;

    /**
     * 创建时间
     */
    @Schema(description = "创建时间")
    private Date createTime;

    /**
     * 更新时间
     */
    @Schema(description = "更新时间")
    private Date updateTime;

    /**
     * 是否删除
     */
    @Schema(hidden = true)
    @TableLogic
    private Integer isDelete;


    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(getClass().getSimpleName());
        sb.append(" [");
        sb.append("Hash = ").append(hashCode());
        sb.append(", id=").append(id);
        sb.append(", userAccount=").append(userAccount);
        sb.append(", userPassword=").append(userPassword);
        sb.append(", userName=").append(userName);
        sb.append(", userAvatar=").append(userAvatar);
        sb.append(", userProfile=").append(userProfile);
        sb.append(", userRole=").append(userRole);
        sb.append(", vipExpireTime=").append(vipExpireTime);
        sb.append(", vipCode=").append(vipCode);
        sb.append(", vipNumber=").append(vipNumber);
        sb.append(", shareCode=").append(shareCode);
        sb.append(", inviteUser=").append(inviteUser);
        sb.append(", editTime=").append(editTime);
        sb.append(", createTime=").append(createTime);
        sb.append(", updateTime=").append(updateTime);
        sb.append(", isDelete=").append(isDelete);
        sb.append("]");
        return sb.toString();
    }
}