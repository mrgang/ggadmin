/**
 * 本地文件存储记录编辑与删除接口模块
 */
import request from '@/utils/request'

/** 新增记录 */
export function add(data) {
  return request({
    url: 'api/localStorage',
    method: 'post',
    data
  })
}

/** 批量删除记录 */
export function del(ids) {
  return request({
    url: 'api/localStorage/',
    method: 'delete',
    data: ids
  })
}

/** 修改记录 */
export function edit(data) {
  return request({
    url: 'api/localStorage',
    method: 'put',
    data
  })
}

/** 下载单个本地文件（blob） */
export function download(id) {
  return request({
    url: 'api/localStorage/download/' + id,
    method: 'get',
    responseType: 'blob'
  })
}

/** 预览单个本地文件（blob，安全类型内联） */
export function preview(id) {
  return request({
    url: 'api/localStorage/preview/' + id,
    method: 'get',
    responseType: 'blob'
  })
}

/** 获取上传配置 */
export function uploadConfig() {
  return request({ url: 'api/localStorage/uploadConfig', method: 'get' })
}

/** 初始化分块上传会话 */
export function initChunkUpload(data) {
  return request({ url: 'api/localStorage/chunk/init', method: 'post', data })
}

/** 上传单个分块 */
export function uploadChunk(uploadId, index, file) {
  const data = new FormData()
  data.append('file', file)
  return request({
    url: `api/localStorage/chunk/${uploadId}/part/${index}`,
    method: 'post',
    data,
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

/** 完成分块上传 */
export function completeChunkUpload(uploadId) {
  return request({ url: `api/localStorage/chunk/${uploadId}/complete`, method: 'post' })
}

/** 取消分块上传会话 */
export function abortChunkUpload(uploadId) {
  return request({ url: `api/localStorage/chunk/${uploadId}`, method: 'delete' })
}

export default { add, edit, del, download, preview, uploadConfig, initChunkUpload, uploadChunk, completeChunkUpload, abortChunkUpload }
