package com.xiaokai.kimopic.manager.upload;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.NumberUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import com.qcloud.cos.model.PutObjectResult;
import com.qcloud.cos.model.ciModel.persistence.CIObject;
import com.qcloud.cos.model.ciModel.persistence.ImageInfo;
import com.qcloud.cos.model.ciModel.persistence.ProcessResults;
import com.xiaokai.kimopic.config.CosClientConfig;
import com.xiaokai.kimopic.exception.BusinessException;
import com.xiaokai.kimopic.exception.ErrorCode;
import com.xiaokai.kimopic.manager.file.CosManager;
import com.xiaokai.kimopic.model.dto.file.UploadPictureResult;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.util.Date;
import java.util.List;

/**
 * 图片上传模板类
 */

@Slf4j
public abstract class PictureUploadTemplate {

    @Resource
    protected CosManager cosManager;

    @Resource
    protected CosClientConfig cosClientConfig;

    /**
     * 模板方法，定义上传流程
     */
    public final UploadPictureResult uploadPicture(Object inputSource, String uploadPathPrefix) {
        // 1. 校验图片
        validPicture(inputSource);

        // 2. 图片上传地址
        String uuid = RandomUtil.randomString(16);
        String originFilename = getOriginFilename(inputSource);
        String suffix = FileUtil.getSuffix(originFilename);
        // 兼容无扩展名源文件（如文件名以 . 结尾的存量图片），避免生成无扩展名的上传 key，保证 CI 压缩/缩略图 key 正常
        String uploadFilename = StrUtil.isBlank(suffix)
                ? String.format("%s_%s", DateUtil.formatDate(new Date()), uuid)
                : String.format("%s_%s.%s", DateUtil.formatDate(new Date()), uuid, suffix);
        String uploadPath = String.format("/%s/%s", uploadPathPrefix, uploadFilename);

        File file = null;
        try {
            // 3. 创建临时文件
            file = File.createTempFile(uploadPath, null);
            // 处理文件来源（本地或 URL）
            processFile(inputSource, file);

            // 4. 上传图片到对象存储
            PutObjectResult putObjectResult = cosManager.putPictureObject(uploadPath, file);
            ImageInfo imageInfo = putObjectResult.getCiUploadResult().getOriginalInfo().getImageInfo();
            ProcessResults processResults = putObjectResult.getCiUploadResult().getProcessResults();
            List<CIObject> objectList = processResults.getObjectList();
            if (CollUtil.isNotEmpty(objectList)){
                // 依据 key 命名约定识别压缩主图与缩略图（不依赖 CI 返回顺序，兼容 webp 原图场景）
                CIObject compressedCiObject = null;
                CIObject thumbnailCiObject = null;
                for (CIObject ciObject : objectList) {
                    String objectKey = ciObject.getKey();
                    if (StrUtil.isNotBlank(objectKey) && objectKey.contains("_thumbnail.")) {
                        thumbnailCiObject = ciObject;
                    } else {
                        compressedCiObject = ciObject;
                    }
                }
                // 有独立压缩主图：删除原图节省空间（压缩 key 与源 key 相同表示原地覆盖，不能删除，否则图片 404）
                if (compressedCiObject != null) {
                    String compressedKey = StrUtil.removePrefix(compressedCiObject.getKey(), "/");
                    String originKey = StrUtil.removePrefix(uploadPath, "/");
                    if (!compressedKey.equals(originKey)) {
                        deleteOriginFile(uploadPath);
                    }
                    // 封装压缩图返回结果（无缩略图时缩略图指向主图）
                    return buildResult(originFilename, compressedCiObject,
                            thumbnailCiObject != null ? thumbnailCiObject : compressedCiObject, imageInfo);
                }
                // 无独立压缩主图（webp 原图本身已是压缩格式）：主图使用原图，缩略图单独返回
                if (thumbnailCiObject != null) {
                    UploadPictureResult uploadPictureResult = buildResult(originFilename, file, uploadPath, imageInfo);
                    uploadPictureResult.setThumbnailUrl(cosClientConfig.getHost() + "/" + thumbnailCiObject.getKey());
                    return uploadPictureResult;
                }
            }

            // 5. 封装原图返回结果
            return buildResult(originFilename, file, uploadPath, imageInfo);
        } catch (Exception e) {
            log.error("图片上传到对象存储失败", e);
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "上传失败");
        } finally {
            // 6. 清理临时文件
            deleteTempFile(file);
        }
    }

    /**
     * 删除对象存储中的原图（压缩图生成成功后调用）
     * 删除失败仅记录日志，不影响上传主流程
     */
    private void deleteOriginFile(String uploadPath) {
        try {
            cosManager.deleteObject(uploadPath);
            log.info("压缩图生成成功，已删除原图, key = {}", uploadPath);
        } catch (Exception e) {
            log.error("删除原图失败, key = {}", uploadPath, e);
        }
    }

    /**
     * 校验输入源（本地文件或 URL）
     */
    protected abstract void validPicture(Object inputSource);

    /**
     * 获取输入源的原始文件名
     */
    protected abstract String getOriginFilename(Object inputSource);

    /**
     * 处理输入源并生成本地临时文件
     */
    protected abstract void processFile(Object inputSource, File file) throws Exception;

    /**
     * 封装返回结果
     */
    private UploadPictureResult buildResult(String originFilename, File file, String uploadPath, ImageInfo imageInfo) {
        UploadPictureResult uploadPictureResult = new UploadPictureResult();
        int picWidth = imageInfo.getWidth();
        int picHeight = imageInfo.getHeight();
        double picScale = NumberUtil.round(picWidth * 1.0 / picHeight, 2).doubleValue();
        uploadPictureResult.setPicName(FileUtil.mainName(originFilename));
        uploadPictureResult.setPicWidth(picWidth);
        uploadPictureResult.setPicHeight(picHeight);
        uploadPictureResult.setPicScale(picScale);
        uploadPictureResult.setPicFormat(imageInfo.getFormat());
        uploadPictureResult.setPicSize(FileUtil.size(file));
        uploadPictureResult.setPicColor(imageInfo.getAve());
        uploadPictureResult.setUrl(cosClientConfig.getHost() + "/" + uploadPath);
        return uploadPictureResult;
    }

    private UploadPictureResult buildResult(String originFilename, CIObject compressedCiObject, CIObject thumbnailCiObject, ImageInfo imageInfo) {
        UploadPictureResult uploadPictureResult = new UploadPictureResult();
        int picWidth = compressedCiObject.getWidth();
        int picHeight = compressedCiObject.getHeight();
        double picScale = NumberUtil.round(picWidth * 1.0 / picHeight, 2).doubleValue();
        uploadPictureResult.setPicName(FileUtil.mainName(originFilename));
        uploadPictureResult.setPicWidth(picWidth);
        uploadPictureResult.setPicHeight(picHeight);
        uploadPictureResult.setPicScale(picScale);
        uploadPictureResult.setPicFormat(compressedCiObject.getFormat());
        uploadPictureResult.setPicSize(compressedCiObject.getSize().longValue());
        // 设置图片主色调（CI 返回的平均色调，如 0x5a5a5a）
        uploadPictureResult.setPicColor(imageInfo.getAve());
        // 设置图片压缩后的地址
        uploadPictureResult.setUrl(cosClientConfig.getHost() + "/" + compressedCiObject.getKey());
        // 设置图片缩略图地址
        uploadPictureResult.setThumbnailUrl(cosClientConfig.getHost() + "/" + thumbnailCiObject.getKey());
        return uploadPictureResult;
    }


    /**
     * 删除临时文件
     */
    public void deleteTempFile(File file) {
        if (file == null) {
            return;
        }
        boolean deleteResult = file.delete();
        if (!deleteResult) {
            log.error("file delete error, filepath = {}", file.getAbsolutePath());
        }
    }
}
