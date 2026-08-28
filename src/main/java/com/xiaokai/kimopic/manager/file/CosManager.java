package com.xiaokai.kimopic.manager.file;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.qcloud.cos.COSClient;
import com.qcloud.cos.model.COSObject;
import com.qcloud.cos.model.COSObjectSummary;
import com.qcloud.cos.model.GetObjectRequest;
import com.qcloud.cos.model.ListObjectsRequest;
import com.qcloud.cos.model.ObjectListing;
import com.qcloud.cos.model.PutObjectRequest;
import com.qcloud.cos.model.PutObjectResult;
import com.qcloud.cos.model.ciModel.persistence.PicOperations;
import com.xiaokai.kimopic.config.CosClientConfig;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
public class CosManager {
    @Resource
    private CosClientConfig cosClientConfig;

    @Resource
    private COSClient cosClient;

    // ...一些操作COS的方法

    /**
     * 上传对象
     *
     * @param key  唯一键
     * @param file 文件
     */
    public PutObjectResult putObject(String key, File file) {
        PutObjectRequest putObjectRequest = new PutObjectRequest(cosClientConfig.getBucket(), key,
                file);
        return cosClient.putObject(putObjectRequest);
    }

    /**
     * 下载对象
     *
     * @param key 唯一键
     */
    public COSObject getObject(String key) {
        GetObjectRequest getObjectRequest = new GetObjectRequest(cosClientConfig.getBucket(), key);
        return cosClient.getObject(getObjectRequest);
    }

    /**
     * 上传对象（附带图片信息）
     * 例如：获取图片信息、图片压缩等
     *
     * @param key  唯一键
     * @param file 文件
     */
    public PutObjectResult putPictureObject(String key, File file) {
        PutObjectRequest putObjectRequest = new PutObjectRequest(cosClientConfig.getBucket(), key,
                file);
        // 对图片进行处理（获取基本信息也被视作为一种处理）
        PicOperations picOperations = new PicOperations();
        // 1 表示返回原图信息
        picOperations.setIsPicInfo(1);
        List<PicOperations.Rule> rules = new ArrayList<>();
        // 图片压缩（转成 webp 格式）
        String webpKey = FileUtil.mainName(key) + ".webp";
        PicOperations.Rule compressRule = new PicOperations.Rule();
        compressRule.setRule("imageMogr2/format/webp");
        compressRule.setBucket(cosClientConfig.getBucket());
        compressRule.setFileId(webpKey);
        rules.add(compressRule);

        if (file.length() > 1024 * 20){
            // 缩略图处理
            PicOperations.Rule thumbnailRule = new PicOperations.Rule();
            thumbnailRule.setBucket(cosClientConfig.getBucket());
            String thumbnailKey = FileUtil.mainName(key) + "_thumbnail." + FileUtil.getSuffix(key);
            thumbnailRule.setFileId(thumbnailKey);
            // 缩放规则 /thumbnail/<Width>x<Height>>（如果大于原图宽高，则不处理）
            thumbnailRule.setRule(String.format("imageMogr2/thumbnail/%sx%s>", 128, 128));
            rules.add(thumbnailRule);
        }
        // 构造处理参数
        picOperations.setRules(rules);
        putObjectRequest.setPicOperations(picOperations);
        return cosClient.putObject(putObjectRequest);
    }

    /**
     * 删除图片关联的所有对象（原图、webp 压缩图、缩略图）
     * 图片 URL 由 host 和对象 key 拼接而成，key 以 / 开头（拼接时可能出现双斜杠，需归一化）
     *
     * @param url 图片访问 URL（数据库中存储的地址）
     */
    @Async
    public void deletePictureObjects(String url) {
        if (StrUtil.isBlank(url)) {
            return;
        }
        String host = cosClientConfig.getHost();
        int hostIndex = url.indexOf(host);
        if (hostIndex < 0) {
            log.warn("图片 URL 不属于当前 COS 域名，跳过清理, url = {}", url);
            return;
        }
        // 提取对象 key，归一化为单斜杠开头
        String key = url.substring(hostIndex + host.length()).replaceAll("^/+", "/");
        int dotIndex = key.lastIndexOf('.');
        if (dotIndex <= 0) {
            // 无扩展名，直接删除该对象
            deleteObject(key);
            return;
        }
        // 主文件名（含目录、不含扩展名），作为前缀匹配原图/压缩图/缩略图
        String mainKey = key.substring(0, dotIndex);
        ListObjectsRequest listObjectsRequest = new ListObjectsRequest();
        listObjectsRequest.setBucketName(cosClientConfig.getBucket());
        listObjectsRequest.setPrefix(mainKey);
        ObjectListing objectListing;
        do {
            objectListing = cosClient.listObjects(listObjectsRequest);
            for (COSObjectSummary summary : objectListing.getObjectSummaries()) {
                String objectKey = summary.getKey();
                // 仅删除主文件名完全匹配的对象（含 _thumbnail 缩略图），避免前缀误删同目录其他文件
                int objectDotIndex = objectKey.lastIndexOf('.');
                String objectMainKey = objectDotIndex > 0 ? objectKey.substring(0, objectDotIndex) : objectKey;
                if (objectMainKey.equals(mainKey) || objectMainKey.equals(mainKey + "_thumbnail")) {
                    cosClient.deleteObject(cosClientConfig.getBucket(), objectKey);
                    log.info("删除图片对象成功, key = {}", objectKey);
                }
            }
            // 分页继续
            listObjectsRequest.setMarker(objectListing.getNextMarker());
        } while (objectListing.isTruncated());
    }


    /**
     * 删除对象
     *
     * @param key 唯一键
     */
    public void deleteObject(String key) {
        cosClient.deleteObject(cosClientConfig.getBucket(), key);
    }



}
