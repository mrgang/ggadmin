import { defineStore } from 'pinia'
import { login, getInfo, logout } from '@/api/login'
import { getToken, setToken, removeToken } from '@/utils/auth'

// 强制改密标记在刷新页面后仍需保留，避免通过刷新绕过
const MUST_CHANGE_KEY = 'mustChangePassword'
function readMustChangeFlag() {
  try {
    return window.sessionStorage.getItem(MUST_CHANGE_KEY) === 'true'
  } catch (e) {
    return false
  }
}
function persistMustChangeFlag(value) {
  try {
    if (value) {
      window.sessionStorage.setItem(MUST_CHANGE_KEY, 'true')
    } else {
      window.sessionStorage.removeItem(MUST_CHANGE_KEY)
    }
  } catch (e) {
    // 存储不可用时退化为仅内存状态
  }
}

export const useUserStore = defineStore('user', {
  state: () => ({
    token: getToken(),
    user: {},
    roles: [],
    permissions: [],
    // 首次登录仍使用默认密码，需强制修改
    mustChangePassword: readMustChangeFlag(),
    // 第一次加载菜单时用到
    loadMenus: false
  }),
  actions: {
    setMustChangePassword(value) {
      this.mustChangePassword = value === true
      persistMustChangeFlag(this.mustChangePassword)
    },
    setUserInfo(res) {
      const roles = Array.isArray(res.roles) ? res.roles : []
      const permissions = Array.isArray(res.permissions) ? res.permissions : []
      // 如果没有任何角色编码，则赋予默认占位值，避免路由守卫循环拉取用户信息
      this.roles = roles.length === 0 ? ['ROLE_SYSTEM_DEFAULT'] : roles
      this.permissions = permissions
      this.user = res.user || {}
      // GetInfo 也可能带回该标记（如刷新页面后），显式布尔值才更新
      if (typeof res.mustChangePassword === 'boolean') {
        this.setMustChangePassword(res.mustChangePassword)
      }
    },
    clearSession() {
      this.token = ''
      this.roles = []
      this.permissions = []
      this.setMustChangePassword(false)
      removeToken()
    },
    // 密码修改成功后清除强制改密标记
    clearMustChangePassword() {
      this.setMustChangePassword(false)
    },
    // 登录
    Login(userInfo) {
      const rememberMe = userInfo.rememberMe
      return new Promise((resolve, reject) => {
        login(userInfo.username, userInfo.password, userInfo.code, userInfo.uuid).then(res => {
          setToken(res.token, rememberMe)
          this.token = res.token
          this.setUserInfo(res.user)
          // 登录响应顶层的强制改密标记（兼容放在 user 内的情况）
          this.setMustChangePassword(res.mustChangePassword === true ||
            (res.user && res.user.mustChangePassword === true))
          this.loadMenus = true
          resolve()
        }).catch(error => {
          reject(error)
        })
      })
    },
    // 获取用户信息
    GetInfo() {
      return new Promise((resolve, reject) => {
        getInfo().then(res => {
          this.setUserInfo(res)
          resolve(res)
        }).catch(error => {
          reject(error)
        })
      })
    },
    // 登出
    LogOut() {
      return new Promise((resolve, reject) => {
        logout().then(() => {
          this.clearSession()
          resolve()
        }).catch(error => {
          this.clearSession()
          reject(error)
        })
      })
    },
    updateLoadMenus() {
      this.loadMenus = false
    }
  }
})
