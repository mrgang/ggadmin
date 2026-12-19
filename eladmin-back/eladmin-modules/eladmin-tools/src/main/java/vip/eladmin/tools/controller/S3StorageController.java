/*
 *  Copyright 2019-2025 Zheng Jie
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package vip.eladmin.tools.controller;

import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import lombok.RequiredArgsConstructor;
import vip.eladmin.common.annotation.AllowedSortFields;
import vip.eladmin.common.annotation.Log;
import vip.eladmin.common.utils.SecurityUtils;
import vip.eladmin.tools.model.req.ChunkUploadInitReq;
import vip.eladmin.tools.model.resp.ChunkUploadInitResp;
import vip.eladmin.tools.model.resp.UploadConfigVo;
import vip.eladmin.tools.service.S3ChunkUploadService;
import vip.eladmin.tools.model.req.S3StorageUpdateReq;
import vip.eladmin.tools.model.resp.S3StorageVo;
import vip.eladmin.tools.service.S3StorageService;
import vip.eladmin.tools.model.query.S3StorageQueryCriteria;
import vip.eladmin.common.model.PageResult;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;

/**
 * amz S3 协议云存储管理
 * @author 郑杰
 * @date 2025-06-25
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/s3Storage")
@Api(tags = "工具：S3协议云存储管理")
public class S3StorageController {

    private final S3StorageService s3StorageService;
    private final S3ChunkUploadService s3ChunkUploadService;

    @GetMapping(value = "/uploadConfig")
    @ApiOperation("获取上传配置")
    @PreAuthorize("@el.check('storage:add')")
    public ResponseEntity<UploadConfigVo> uploadConfig() {
        return ResponseEntity.ok(s3ChunkUploadService.uploadConfig());
    }

    @PostMapping(value = "/chunk/init")
    @ApiOperation("初始化分块上传会话")
    @PreAuthorize("@el.check('storage:add')")
    public ResponseEntity<ChunkUploadInitResp> initChunkUpload(@Validated @RequestBody ChunkUploadInitReq req) {
        return ResponseEntity.ok(s3ChunkUploadService.init(req, SecurityUtils.getCurrentUserId()));
    }

    @PostMapping(value = "/chunk/{uploadId}/part/{index}")
    @ApiOperation("上传单个分块")
    @PreAuthorize("@el.check('storage:add')")
    public ResponseEntity<Object> uploadChunk(@PathVariable String uploadId, @PathVariable int index,
                                              @RequestParam("file") MultipartFile file) {
        s3ChunkUploadService.uploadPart(uploadId, index, file, SecurityUtils.getCurrentUserId());
        return ResponseEntity.ok().build();
    }

    @PostMapping(value = "/chunk/{uploadId}/complete")
    @ApiOperation("完成分块上传并合并")
    @PreAuthorize("@el.check('storage:add')")
    public ResponseEntity<S3StorageVo> completeChunkUpload(@PathVariable String uploadId) {
        return ResponseEntity.ok(s3ChunkUploadService.complete(uploadId, SecurityUtils.getCurrentUserId()));
    }

    @DeleteMapping(value = "/chunk/{uploadId}")
    @ApiOperation("取消分块上传会话")
    @PreAuthorize("@el.check('storage:add')")
    public ResponseEntity<Object> abortChunkUpload(@PathVariable String uploadId) {
        s3ChunkUploadService.abort(uploadId, SecurityUtils.getCurrentUserId());
        return ResponseEntity.ok().build();
    }

    @ApiOperation("导出数据")
    @GetMapping(value = "/download")
    @PreAuthorize("@el.check('storage:list')")
    public void exportS3Storage(HttpServletResponse response, S3StorageQueryCriteria criteria) throws IOException {
        s3StorageService.download(s3StorageService.queryAll(criteria), response);
    }

    @GetMapping
    @ApiOperation("查询文件")
    @PreAuthorize("@el.check('storage:list')")
    public ResponseEntity<PageResult<S3StorageVo>> queryS3Storage(S3StorageQueryCriteria criteria,
            @AllowedSortFields({"id", "createTime", "updateTime", "name", "bucket", "suffix", "type", "size"})
            Pageable pageable){
        return new ResponseEntity<>(s3StorageService.queryAll(criteria, pageable),HttpStatus.OK);
    }

    @PostMapping
    @ApiOperation("上传文件")
    @PreAuthorize("@el.check('storage:add')")
    public ResponseEntity<S3StorageVo> uploadS3Storage(@RequestParam MultipartFile file){
        return new ResponseEntity<>(s3StorageService.upload(file), HttpStatus.OK);
    }

    @Log("下载文件")
    @ApiOperation("下载文件")
    @GetMapping(value = "/download/{id}")
    @PreAuthorize("@el.check('storage:list')")
    public void downloadS3Storage(@PathVariable Long id, HttpServletResponse response) throws IOException {
        s3StorageService.downloadFile(id, response);
    }

    @ApiOperation("预览文件")
    @GetMapping(value = "/preview/{id}")
    @PreAuthorize("@el.check('storage:list')")
    public void previewS3Storage(@PathVariable Long id, HttpServletResponse response) throws IOException {
        s3StorageService.previewFile(id, response);
    }

    @PutMapping
    @Log("修改文件")
    @ApiOperation("修改文件")
    @PreAuthorize("@el.check('storage:edit')")
    public ResponseEntity<Object> updateS3Storage(@Validated @RequestBody S3StorageUpdateReq resources){
        s3StorageService.update(resources);
        return new ResponseEntity<>(HttpStatus.NO_CONTENT);
    }

    @Log("删除多个文件")
    @DeleteMapping
    @ApiOperation("删除多个文件")
    @PreAuthorize("@el.check('storage:del')")
    public ResponseEntity<Object> deleteAllS3Storage(@RequestBody List<Long> ids) {
        s3StorageService.deleteAll(ids);
        return new ResponseEntity<>(HttpStatus.OK);
    }
}
