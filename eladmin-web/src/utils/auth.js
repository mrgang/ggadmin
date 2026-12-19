/**
 * 登录 Token 的 Cookie 存取与清除工具模块
 */
import Cookies from 'js-cookie'
import Config from '@/settings'

const TokenKey = Config.TokenKey

/** Cookie 通用安全属性：SameSite 防止 CSRF，HTTPS 下强制 Secure */
export function cookieSecurityOptions() {
  return {
    sameSite: 'Lax',
    secure: window.location.protocol === 'https:'
  }
}

/** 从 Cookie 读取当前登录 Token */
export function getToken() {
  return Cookies.get(TokenKey)
}

/** 将登录 Token 写入 Cookie（支持记住我持久化天数） */
export function setToken(token, rememberMe) {
  const options = cookieSecurityOptions()
  if (rememberMe) {
    options.expires = Config.tokenCookieExpires
    return Cookies.set(TokenKey, token, options)
  }
  return Cookies.set(TokenKey, token, options)
}

/** 从 Cookie 中清除登录 Token */
export function removeToken() {
  return Cookies.remove(TokenKey)
}
