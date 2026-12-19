/**
 * 自定义按钮权限指令 v-permission，按当前用户菜单权限决定是否移除 DOM 节点（超级管理员默认放行）
 */
import { useUserStore } from '@/store'
import { SUPER_ADMIN_ROLE } from '@/utils/permission'

export default {
  mounted(el, binding) {
    const { value } = binding
    const userStore = useUserStore()
    const roles = userStore.roles || []
    if (roles.includes(SUPER_ADMIN_ROLE)) {
      return
    }
    const permissions = userStore.permissions || []
    if (value && value instanceof Array) {
      if (value.length > 0) {
        const hasPermission = permissions.some(perm => value.includes(perm))
        if (!hasPermission) {
          el.parentNode && el.parentNode.removeChild(el)
        }
      }
    } else {
      throw new Error(`使用方式： v-permission="['user:add','user:edit']"`)
    }
  }
}
