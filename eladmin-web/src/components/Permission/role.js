/**
 * 自定义角色编码指令 v-role，按当前用户持有的角色编码决定是否移除 DOM 节点（超级管理员默认放行）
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
    if (value && value instanceof Array) {
      if (value.length > 0) {
        const hasRole = roles.some(role => value.includes(role))
        if (!hasRole) {
          el.parentNode && el.parentNode.removeChild(el)
        }
      }
    } else {
      throw new Error(`使用方式： v-role="['${SUPER_ADMIN_ROLE}','finance']"`)
    }
  }
}
