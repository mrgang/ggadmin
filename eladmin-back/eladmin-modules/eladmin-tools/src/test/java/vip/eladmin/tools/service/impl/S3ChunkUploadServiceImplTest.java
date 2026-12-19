package vip.eladmin.tools.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;
import vip.eladmin.common.api.ConfigApi;
import vip.eladmin.common.config.properties.FileProperties;
import vip.eladmin.common.constant.SysConfigKeys;
import vip.eladmin.common.exception.BadRequestException;
import vip.eladmin.tools.config.AmzS3Config;
import vip.eladmin.tools.model.req.ChunkUploadInitReq;
import vip.eladmin.tools.model.resp.ChunkUploadInitResp;
import vip.eladmin.tools.repository.S3StorageRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class S3ChunkUploadServiceImplTest {

    private S3Client s3Client;
    private S3ChunkUploadServiceImpl service;

    @BeforeEach
    void setUp() {
        s3Client = mock(S3Client.class);
        AmzS3Config amzS3Config = new AmzS3Config();
        amzS3Config.setDefaultBucket("eladmin");
        amzS3Config.setTimeformat("yyyy-MM");
        FileProperties properties = new FileProperties();
        properties.setMaxSize(100L);
        properties.setChunkSize(1L);
        ConfigApi configApi = mock(ConfigApi.class);
        when(configApi.getInt(eq(SysConfigKeys.FILE_MAX_SIZE), anyInt())).thenReturn(100);
        when(configApi.getInt(eq(SysConfigKeys.FILE_CHUNK_SIZE), anyInt())).thenReturn(1);
        when(s3Client.headBucket(any(HeadBucketRequest.class))).thenReturn(HeadBucketResponse.builder().build());
        when(s3Client.createMultipartUpload(any(CreateMultipartUploadRequest.class)))
                .thenReturn(CreateMultipartUploadResponse.builder().uploadId("s3-upload-id").build());
        service = new S3ChunkUploadServiceImpl(s3Client, amzS3Config, mock(S3StorageRepository.class),
                properties, configApi);
    }

    private static ChunkUploadInitReq request() {
        ChunkUploadInitReq req = new ChunkUploadInitReq();
        req.setFileName("report.pdf");
        req.setFileSize(2L * 1024L);
        return req;
    }

    @Test
    void initCreatesS3MultipartUploadSession() {
        ChunkUploadInitResp resp = service.init(request(), 1L);

        assertNotNull(resp.getUploadId());
        assertEquals(1, resp.getTotalChunks());
        verify(s3Client).createMultipartUpload(any(CreateMultipartUploadRequest.class));
    }

    @Test
    void initReportsS3ConnectionFailureAsBadRequest() {
        when(s3Client.headBucket(any(HeadBucketRequest.class)))
                .thenThrow(SdkClientException.create("Unable to execute HTTP request: eladmin.rustfs"));

        BadRequestException e = assertThrows(BadRequestException.class, () -> service.init(request(), 1L));
        assertTrue(e.getMessage().contains("无法连接 S3 服务"));
    }

    @Test
    void initHandlesS3ExceptionWithoutErrorDetails() {
        when(s3Client.createMultipartUpload(any(CreateMultipartUploadRequest.class)))
                .thenThrow(S3Exception.builder().statusCode(503).message("Service Unavailable").build());

        BadRequestException e = assertThrows(BadRequestException.class, () -> service.init(request(), 1L));
        assertTrue(e.getMessage().contains("Service Unavailable"));
    }
}
