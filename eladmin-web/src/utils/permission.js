import { useUserStore } from '@/store'

/** 内置超级管理员角色编码（后端固定值） */
export const SUPER_ADMIN_ROLE = 'super_admin'

function isSuperAdmin() {
  const userStore = useUserStore()
  const roles = userStore.roles || []
  return roles.includes(SUPER_ADMIN_ROLE)
}

/**
 * 权限码与角色编码校验工具（超级管理员默认放行）
 */
export default {
  install(app) {
    app.config.globalProperties.checkPer = (value) => {
      if (value && value instanceof Array && value.length > 0) {
        if (isSuperAdmin()) {
          return true
        }
        const userStore = useUserStore()
        const permissions = userStore.permissions || []
        return permissions.some(perm => value.includes(perm))
      } else {
        console.error(`need permissions! Like v-permission="['user:add','user:edit']"`)
        return false
      }
    }
    app.config.globalProperties.checkRole = (value) => {
      if (value && value instanceof Array && value.length > 0) {
        if (isSuperAdmin()) {
          return true
        }
        const userStore = useUserStore()
        const roles = userStore.roles || []
        return roles.some(role => value.includes(role))
      } else {
        console.error(`need roles! Like v-role="['${SUPER_ADMIN_ROLE}','finance']"`)
        return false
      }
    }
  }
}
