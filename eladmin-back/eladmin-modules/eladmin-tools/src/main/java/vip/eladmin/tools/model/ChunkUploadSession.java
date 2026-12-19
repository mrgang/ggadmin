package vip.eladmin.tools.model;

import lombok.Data;

import java.io.Serializable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 分块上传会话元数据。
 *
 * <p会话绑定创建者（ownerUserId）：他人即使拿到 uploadId 也无法继续操作该会话。</p>
 */
@Data
public class ChunkUploadSession implements Serializable {

    private String uploadId;
    /** 会话所属用户 ID（归属校验） */
    private Long ownerUserId;
    private String fileName;
    private String customName;
    private Long fileSize;
    private long chunkSize;
    private int totalChunks;
    /** 已上传的分片索引（本地存储） */
    private Map<Integer, Boolean> parts = new ConcurrentHashMap<>();
    /** S3 multipart uploadId */
    private String s3UploadId;
    /** S3 各分片 ETag */
    private Map<Integer, String> partEtags = new ConcurrentHashMap<>();
    /** S3 bucket */
    private String bucket;
    /** S3 objectKey */
    private String objectKey;
    /** 会话创建时间（毫秒） */
    private long createdAt = System.currentTimeMillis();

    /** 最近一次访问时间，用于过期清理 */
    private long lastAccessAt = System.currentTimeMillis();

    public void touch() {
        this.lastAccessAt = System.currentTimeMillis();
    }
}
