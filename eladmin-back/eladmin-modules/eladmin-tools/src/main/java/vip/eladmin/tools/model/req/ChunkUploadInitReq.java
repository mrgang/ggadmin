package vip.eladmin.tools.model.req;

import io.swagger.annotations.ApiModelProperty;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

/**
 * 分块上传初始化请求
 */
@Data
public class ChunkUploadInitReq {

    /** 原始文件名（含扩展名） */
    @NotBlank
    @ApiModelProperty(value = "原始文件名", required = true)
    private String fileName;

    /** 文件总大小（字节） */
    @NotNull
    @ApiModelProperty(value = "文件总大小（字节）", required = true)
    private Long fileSize;

    /** 展示用自定义名称，可为空（S3 侧允许为空） */
    @ApiModelProperty("自定义名称")
    private String customName;
}
