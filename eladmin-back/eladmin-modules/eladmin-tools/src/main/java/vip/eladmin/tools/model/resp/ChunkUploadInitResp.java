package vip.eladmin.tools.model.resp;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 分块上传会话初始化响应
 */
@Data
@AllArgsConstructor
public class ChunkUploadInitResp {
    /** 会话 ID（后续分片上传、完成、取消均携带此 ID） */
    private String uploadId;
    /** 本次会话约定的单片大小（MB） */
    private long chunkSize;
    /** 预计分片数量 */
    private int totalChunks;
}
