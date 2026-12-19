import router, { CHANGE_PASSWORD_PATH } from './routers'
import { useUserStore, usePermissionStore, useSettingsStore } from '@/store'
import Config from '@/settings'
import NProgress from 'nprogress'
import 'nprogress/nprogress.css'
import { getToken } from '@/utils/auth'
import { buildMenus } from '@/api/system/menu'
import { filterAsyncRouter } from '@/store/modules/permission'

NProgress.configure({ showSpinner: false })

const whiteList = ['/login']

router.beforeEach(async(to, from) => {
  const settingsStore = useSettingsStore()
  const userStore = useUserStore()

  if (to.meta && to.meta.title) {
    document.title = to.meta.title + ' - ' + (settingsStore.title || Config.title)
  }
  NProgress.start()

  // 首次登录强制改密：未修改初始密码前仅允许停留在改密页
  if (getToken() && userStore.mustChangePassword) {
    if (to.path === CHANGE_PASSWORD_PATH) {
      return true
    }
    NProgress.done()
    return { path: CHANGE_PASSWORD_PATH, replace: true }
  }

  if (getToken()) {
    if (to.path === '/login') {
      NProgress.done()
      return { path: '/' }
    }
    if (userStore.roles.length === 0) {
      try {
        await userStore.GetInfo()
        // 刷新页面后从 GetInfo 恢复强制改密标记时同样拦截
        if (userStore.mustChangePassword && to.path !== CHANGE_PASSWORD_PATH) {
          NProgress.done()
          return { path: CHANGE_PASSWORD_PATH, replace: true }
        }
        return await loadMenus(to)
      } catch (e) {
        try {
          await userStore.LogOut()
        } catch (err) {
          // 忽略登出异常
        }
        location.reload()
        return false
      }
    } else if (userStore.loadMenus) {
      try {
        return await loadMenus(to, true)
      } catch (e) {
        NProgress.done()
        return false
      }
    }
    return true
  } else {
    if (whiteList.includes(to.path)) {
      return true
    }
    NProgress.done()
    return {
      path: '/login',
      query: { redirect: to.fullPath }
    }
  }
})

/**
 * 拉取当前用户菜单并分别注册侧边栏展示路由与扁平化实际路由
 *
 * @param {Object} to 目标路由对象
 * @param {boolean} afterLogin 是否为刚登录后的首次路由加载
 */
export async function loadMenus(to, afterLogin = false) {
  const permissionStore = usePermissionStore()
  const userStore = useUserStore()

  const menus = await buildMenus()
  const sidebarRoutes = filterAsyncRouter(JSON.parse(JSON.stringify(menus)))
  const rewriteRoutes = filterAsyncRouter(JSON.parse(JSON.stringify(menus)), false, true)
  rewriteRoutes.push({ path: '/:pathMatch(.*)*', redirect: '/404', hidden: true })

  permissionStore.GenerateRoutes(rewriteRoutes)
  permissionStore.SetSidebarRouters(sidebarRoutes)
  rewriteRoutes.forEach(route => {
    router.addRoute(route)
  })
  userStore.updateLoadMenus()

  // 首次登录可能沿用上一个账号的地址，用当前账号的路由重新匹配
  const resolved = router.resolve(to.fullPath)
  const unavailable = resolved.path === '/404' && resolved.redirectedFrom
  return { path: afterLogin && unavailable ? '/dashboard' : to.fullPath, replace: true }
}

router.afterEach(() => {
  NProgress.done()
})
