package vip.eladmin.tools.service;

import vip.eladmin.tools.model.req.ChunkUploadInitReq;
import vip.eladmin.tools.model.resp.ChunkUploadInitResp;
import vip.eladmin.tools.model.resp.S3StorageVo;
import vip.eladmin.tools.model.resp.UploadConfigVo;
import org.springframework.web.multipart.MultipartFile;

/**
 * S3 存储分块上传服务
 */
public interface S3ChunkUploadService {
    UploadConfigVo uploadConfig();

    ChunkUploadInitResp init(ChunkUploadInitReq req, Long ownerUserId);

    void uploadPart(String uploadId, int index, MultipartFile part, Long ownerUserId);

    S3StorageVo complete(String uploadId, Long ownerUserId);

    void abort(String uploadId, Long ownerUserId);
}
