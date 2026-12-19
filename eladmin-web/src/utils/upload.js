/**
 * 通用表单文件上传工具（multipart/form-data）。
 * 复用统一 axios 实例：拦截器负责携带 Token 及 FormData 头处理。
 */
import service from '@/utils/request'

/** 上传单个文件到指定接口地址 */
export function upload(api, file) {
  const data = new FormData()
  data.append('file', file)
  // 保留与原生 axios.post 一致的 { data } 返回结构，兼容既有调用方读取 res.data.url
  return service.post(api, data).then(res => ({ data: res }))
}
