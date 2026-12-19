package vip.eladmin.tools.model.resp;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 上传配置（供前端分片上传使用）
 */
@Data
@AllArgsConstructor
public class UploadConfigVo {
    /** 单文件总上限（MB） */
    private long maxSize;
    /** 单片大小（MB） */
    private long chunkSize;
}
