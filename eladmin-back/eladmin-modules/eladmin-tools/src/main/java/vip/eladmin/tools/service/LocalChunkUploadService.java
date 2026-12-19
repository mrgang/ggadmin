package vip.eladmin.tools.service;

import vip.eladmin.tools.model.req.ChunkUploadInitReq;
import vip.eladmin.tools.model.resp.ChunkUploadInitResp;
import vip.eladmin.tools.model.resp.LocalStorageVo;
import vip.eladmin.tools.model.resp.UploadConfigVo;
import org.springframework.web.multipart.MultipartFile;

/**
 * 本地存储分块上传服务
 */
public interface LocalChunkUploadService {
    UploadConfigVo uploadConfig();

    ChunkUploadInitResp init(ChunkUploadInitReq req, Long ownerUserId);

    void uploadPart(String uploadId, int index, MultipartFile part, Long ownerUserId);

    LocalStorageVo complete(String uploadId, Long ownerUserId);

    void abort(String uploadId, Long ownerUserId);
}
