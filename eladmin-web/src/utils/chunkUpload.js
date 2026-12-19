/**
 * 通用分块上传工具（串行上传，单片失败有限重试，显式取消或重试耗尽后终止会话）。
 *
 * @param {Object} options
 * @param {File} options.file 待上传文件
 * @param {String} options.fileName 原始文件名（含扩展名）
 * @param {String} [options.customName] 展示用自定义名称
 * @param {Object} options.api 提供 uploadConfig/initChunkUpload/uploadChunk/completeChunkUpload/abortChunkUpload 五个方法
 * @param {Function} [options.onProgress] 进度回调(0-100)
 * @param {AbortSignal} [options.signal] 可选取消信号，触发后终止上传
 * @returns {Promise<Object>} complete 接口返回的存储记录
 */

// 单片最大尝试次数与退避基数（毫秒）
const MAX_CHUNK_ATTEMPTS = 3
const RETRY_BACKOFF_MS = 200

function createAbortError() {
  if (typeof DOMException === 'function') {
    return new DOMException('上传已取消', 'AbortError')
  }
  const error = new Error('上传已取消')
  error.name = 'AbortError'
  return error
}

export async function chunkUpload({ file, fileName, customName, api, onProgress, signal }) {
  const throwIfAborted = () => {
    if (signal && signal.aborted) {
      throw createAbortError()
    }
  }
  const wait = (ms) => new Promise(resolve => setTimeout(resolve, ms))

  const report = (percent) => {
    if (typeof onProgress === 'function') {
      onProgress(Math.max(0, Math.min(100, Math.round(percent))))
    }
  }

  const config = await api.uploadConfig()
  const chunkSizeBytes = Math.max(1, Number(config.chunkSize) || 1) * 1024 * 1024
  const fileSize = file.size || 0

  const initResp = await api.initChunkUpload({
    fileName: fileName || file.name,
    fileSize,
    customName: customName || ''
  })
  const { uploadId } = initResp
  const total = Math.max(1, Number(initResp.totalChunks) || Math.ceil(fileSize / chunkSizeBytes))
  let uploaded = 0

  try {
    for (let index = 0; index < total; index++) {
      throwIfAborted()
      const start = index * chunkSizeBytes
      const end = Math.min(start + chunkSizeBytes, fileSize)
      const part = file.slice(start, end)

      // 单片有限重试：仅在所有尝试都失败后才向外抛出并终止会话
      let lastError
      let succeeded = false
      for (let attempt = 1; attempt <= MAX_CHUNK_ATTEMPTS; attempt++) {
        throwIfAborted()
        try {
          await api.uploadChunk(uploadId, index, part)
          succeeded = true
          break
        } catch (e) {
          lastError = e
          if (signal && signal.aborted) {
            break
          }
          if (attempt < MAX_CHUNK_ATTEMPTS) {
            await wait(RETRY_BACKOFF_MS * attempt)
          }
        }
      }
      throwIfAborted()
      if (!succeeded) {
        throw lastError
      }

      uploaded = index + 1
      report((uploaded / total) * 100)
    }
    throwIfAborted()
    const result = await api.completeChunkUpload(uploadId)
    report(100)
    return result
  } catch (e) {
    // 仅在显式取消或某分片重试耗尽时终止会话；普通瞬时失败已被重试消化
    try {
      await api.abortChunkUpload(uploadId)
    } catch (ignored) {
      // 取消失败不影响原始错误
    }
    throw e
  }
}
