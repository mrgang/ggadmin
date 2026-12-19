/**
 * S3 协议对象存储文件访问与批量删除接口模块
 */
import request from '@/utils/request'

/** 通过后端鉴权下载文件（blob），不暴露桶访问地址 */
export function download(id) {
  return request({
    url: 'api/s3Storage/download/' + id,
    method: 'get',
    responseType: 'blob'
  })
}

/** 通过后端鉴权预览文件（blob，安全类型内联） */
export function preview(id) {
  return request({
    url: 'api/s3Storage/preview/' + id,
    method: 'get',
    responseType: 'blob'
  })
}

/** 批量删除记录 */
export function del(ids) {
  return request({
    url: 'api/s3Storage',
    method: 'delete',
    data: ids
  })
}

/** 修改记录 */
export function edit(data) {
  return request({
    url: 'api/s3Storage',
    method: 'put',
    data
  })
}

/** 获取上传配置 */
export function uploadConfig() {
  return request({ url: 'api/s3Storage/uploadConfig', method: 'get' })
}

/** 初始化分块上传会话 */
export function initChunkUpload(data) {
  return request({ url: 'api/s3Storage/chunk/init', method: 'post', data })
}

/** 上传单个分块 */
export function uploadChunk(uploadId, index, file) {
  const data = new FormData()
  data.append('file', file)
  return request({
    url: `api/s3Storage/chunk/${uploadId}/part/${index}`,
    method: 'post',
    data,
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

/** 完成分块上传 */
export function completeChunkUpload(uploadId) {
  return request({ url: `api/s3Storage/chunk/${uploadId}/complete`, method: 'post' })
}

/** 取消分块上传会话 */
export function abortChunkUpload(uploadId) {
  return request({ url: `api/s3Storage/chunk/${uploadId}`, method: 'delete' })
}

export default { edit, del, download, preview, uploadConfig, initChunkUpload, uploadChunk, completeChunkUpload, abortChunkUpload }
