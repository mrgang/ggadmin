package vip.eladmin.tools.service.impl;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.IdUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import vip.eladmin.common.api.ConfigApi;
import vip.eladmin.common.config.properties.FileProperties;
import vip.eladmin.common.exception.BadRequestException;
import vip.eladmin.common.utils.FileUtil;
import vip.eladmin.common.utils.StringUtils;
import vip.eladmin.tools.config.AmzS3Config;
import vip.eladmin.tools.model.ChunkUploadSession;
import vip.eladmin.tools.model.entity.S3Storage;
import vip.eladmin.tools.model.req.ChunkUploadInitReq;
import vip.eladmin.tools.model.resp.ChunkUploadInitResp;
import vip.eladmin.tools.model.resp.S3StorageVo;
import vip.eladmin.tools.model.resp.UploadConfigVo;
import vip.eladmin.tools.repository.S3StorageRepository;
import vip.eladmin.tools.service.S3ChunkUploadService;
import vip.eladmin.common.utils.FileTypeWhitelist;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * S3（RustFS）分块上传实现，基于 S3 Multipart Upload API。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class S3ChunkUploadServiceImpl implements S3ChunkUploadService {

    private final S3Client s3Client;
    private final AmzS3Config amzS3Config;
    private final S3StorageRepository s3StorageRepository;
    private final FileProperties properties;
    private final ConfigApi configApi;

    private final Map<String, ChunkUploadSession> sessions = new ConcurrentHashMap<>();

    @Override
    public UploadConfigVo uploadConfig() {
        return new UploadConfigVo(
                ChunkUploadSupport.resolveMaxSizeMb(configApi, properties),
                ChunkUploadSupport.resolveChunkSizeMb(configApi, properties));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ChunkUploadInitResp init(ChunkUploadInitReq req, Long ownerUserId) {
        String fileName = StorageSupport.extractOriginalFileName(req.getFileName());
        if (StringUtils.isBlank(fileName)) {
            throw new BadRequestException("文件名不能为空");
        }
        if (fileName.length() > StorageSupport.MAX_NAME_LENGTH) {
            throw new BadRequestException("文件名最多 255 个字符");
        }
        long maxSizeMb = ChunkUploadSupport.resolveMaxSizeMb(configApi, properties);
        ChunkUploadSupport.checkSize(maxSizeMb, req.getFileSize());
        // 限制同一用户的活跃分片会话数量，避免资源耗尽
        ChunkUploadSupport.checkOwnerSessionLimit(sessions, ownerUserId);
        long chunkSizeMb = ChunkUploadSupport.resolveChunkSizeMb(configApi, properties);
        long chunkSizeBytes = chunkSizeMb * 1024L * 1024L;
        int totalChunks = ChunkUploadSupport.calculateTotalChunks(req.getFileSize(), chunkSizeBytes);

        String bucketName = amzS3Config.getDefaultBucket();
        ensureBucket(bucketName);

        String suffix = FileUtil.getUploadExtension(fileName).toLowerCase(Locale.ROOT);
        String storedName = StringUtils.isBlank(suffix) ? IdUtil.simpleUUID() : IdUtil.simpleUUID() + "." + suffix;
        String objectKey = DateUtil.format(new Date(), amzS3Config.getTimeformat()) + "/" + storedName;

        String s3UploadId;
        try {
            CreateMultipartUploadResponse response = s3Client.createMultipartUpload(
                    CreateMultipartUploadRequest.builder().bucket(bucketName).key(objectKey).build());
            s3UploadId = response.uploadId();
        } catch (S3Exception e) {
            throw new BadRequestException("初始化 S3 分片上传失败: " + s3ErrorMessage(e));
        } catch (SdkException e) {
            log.error("初始化 S3 分片上传失败：无法连接 S3 服务", e);
            throw new BadRequestException("初始化 S3 分片上传失败：无法连接 S3 服务，请检查 S3_ENDPOINT 与凭据配置");
        }

        String uploadId = IdUtil.simpleUUID();
        ChunkUploadSession session = new ChunkUploadSession();
        session.setUploadId(uploadId);
        session.setOwnerUserId(ownerUserId);
        session.setFileName(fileName);
        session.setCustomName(req.getCustomName());
        session.setFileSize(req.getFileSize());
        session.setChunkSize(chunkSizeMb);
        session.setTotalChunks(totalChunks);
        session.setS3UploadId(s3UploadId);
        session.setBucket(bucketName);
        session.setObjectKey(objectKey);
        sessions.put(uploadId, session);
        return new ChunkUploadInitResp(uploadId, chunkSizeMb, totalChunks);
    }

    @Override
    public void uploadPart(String uploadId, int index, MultipartFile part, Long ownerUserId) {
        ChunkUploadSession session = ChunkUploadSupport.requireOwnedSession(sessions, uploadId, ownerUserId);
        if (index < 0 || index >= session.getTotalChunks()) {
            throw new BadRequestException("分片序号超出范围");
        }
        long chunkSizeBytes = session.getChunkSize() * 1024L * 1024L;
        if (part.getSize() > chunkSizeBytes) {
            throw new BadRequestException("分片大小超限");
        }
        if (index == 0) {
            // 首片携带文件头：校验魔数与扩展名相符，防伪装后缀
            try (InputStream head = part.getInputStream()) {
                FileTypeWhitelist.verifyMagic(session.getFileName(), head);
            } catch (IllegalArgumentException e) {
                throw new BadRequestException(e.getMessage());
            } catch (IOException e) {
                throw new BadRequestException("无法读取分片内容");
            }
        }
        try (InputStream in = part.getInputStream()) {
            UploadPartResponse response = s3Client.uploadPart(
                    UploadPartRequest.builder()
                            .bucket(session.getBucket())
                            .key(session.getObjectKey())
                            .uploadId(session.getS3UploadId())
                            .partNumber(index + 1)
                            .build(),
                    RequestBody.fromInputStream(in, part.getSize()));
            session.getPartEtags().put(index, response.eTag());
        } catch (S3Exception e) {
            throw new BadRequestException("上传分片失败: " + s3ErrorMessage(e));
        } catch (Exception e) {
            log.error("上传分片失败", e);
            throw new BadRequestException("上传分片失败: " + e.getMessage());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public S3StorageVo complete(String uploadId, Long ownerUserId) {
        ChunkUploadSession session = ChunkUploadSupport.requireOwnedSession(sessions, uploadId, ownerUserId);
        // 合并前再次校验文件类型，拒绝脚本/可执行文件等危险后缀
        try {
            FileTypeWhitelist.validate(session.getFileName());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        }
        int total = session.getTotalChunks();
        List<CompletedPart> completedParts = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            String etag = session.getPartEtags().get(i);
            if (etag == null) {
                throw new BadRequestException("分片 " + i + " 尚未上传，无法完成合并");
            }
            completedParts.add(CompletedPart.builder().partNumber(i + 1).eTag(etag).build());
        }
        completedParts.sort(Comparator.comparingInt(CompletedPart::partNumber));
        try {
            s3Client.completeMultipartUpload(CompleteMultipartUploadRequest.builder()
                    .bucket(session.getBucket())
                    .key(session.getObjectKey())
                    .uploadId(session.getS3UploadId())
                    .multipartUpload(CompletedMultipartUpload.builder().parts(completedParts).build())
                    .build());
        } catch (S3Exception e) {
            throw new BadRequestException("合并分片失败: " + s3ErrorMessage(e));
        }

        String fileName = session.getFileName();
        String suffix = FileUtil.getUploadExtension(fileName).toLowerCase(Locale.ROOT);
        String type = FileUtil.getFileType(suffix);
        String mimeType = StorageSupport.resolveMimeType(fileName, null);
        String displayName = StorageSupport.resolveCreateDisplayName(session.getCustomName(), fileName, suffix);
        if (StringUtils.isBlank(displayName)) {
            displayName = fileName;
        }
        S3Storage storage = new S3Storage();
        storage.setName(displayName);
        storage.setBucket(session.getBucket());
        storage.setSuffix(suffix);
        storage.setType(type);
        storage.setMimeType(mimeType);
        storage.setSize(session.getFileSize());
        storage.setObjectKey(session.getObjectKey());
        S3StorageVo vo = S3StorageVo.from(s3StorageRepository.save(storage));
        sessions.remove(uploadId);
        return vo;
    }

    @Override
    public void abort(String uploadId, Long ownerUserId) {
        ChunkUploadSession session = ChunkUploadSupport.requireOwnedSession(sessions, uploadId, ownerUserId);
        try {
            s3Client.abortMultipartUpload(AbortMultipartUploadRequest.builder()
                    .bucket(session.getBucket())
                    .key(session.getObjectKey())
                    .uploadId(session.getS3UploadId())
                    .build());
        } catch (S3Exception e) {
            log.warn("取消 S3 分片上传失败: {}", s3ErrorMessage(e));
        }
        sessions.remove(uploadId);
    }

    private void ensureBucket(String bucketName) {
        try {
            s3Client.headBucket(HeadBucketRequest.builder().bucket(bucketName).build());
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                try {
                    s3Client.createBucket(CreateBucketRequest.builder().bucket(bucketName).build());
                } catch (S3Exception ce) {
                    throw new BadRequestException("创建存储桶失败: " + s3ErrorMessage(ce));
                }
            } else {
                throw new BadRequestException("检查存储桶失败: " + s3ErrorMessage(e));
            }
        } catch (SdkException e) {
            log.error("检查 S3 存储桶失败：无法连接 S3 服务", e);
            throw new BadRequestException("无法连接 S3 服务，请检查 S3_ENDPOINT 与凭据配置");
        }
    }

    /** SDK 在连接层失败时 awsErrorDetails() 可能为 null，避免空指针被兜底成 500。 */
    private static String s3ErrorMessage(S3Exception e) {
        return e.awsErrorDetails() != null ? e.awsErrorDetails().errorMessage() : e.getMessage();
    }
}
