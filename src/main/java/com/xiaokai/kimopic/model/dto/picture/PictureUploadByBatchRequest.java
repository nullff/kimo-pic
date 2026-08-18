package com.xiaokai.kimopic.model.dto.picture;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

@Schema(description = "批量上传图片请求参数")
@Data
public class PictureUploadByBatchRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 搜索词
     */
    @Schema(description = "搜索词")
    private String searchText;

    /**
     * 抓取数量
     */
    @Schema(description = "抓取数量")
    private Integer count = 10;

    /**
     * 名称前缀
     */
    @Schema(description = "名称前缀")
    private String namePrefix;

}
