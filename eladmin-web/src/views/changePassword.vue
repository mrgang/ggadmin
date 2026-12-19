<template>
  <div class="force-change-page">
    <update-pass :force="mustChangePassword" />
  </div>
</template>

<script>
import { useUserStore } from '@/store'
import updatePass from '@/views/system/user/center/updatePass.vue'

/**
 * 首次登录强制改密页：复用个人中心的改密组件，
 * 通过 force 属性禁止关闭，直到密码修改成功。
 */
export default {
  name: 'ChangePassword',
  components: { updatePass },
  computed: {
    mustChangePassword() {
      return useUserStore().mustChangePassword
    }
  },
  created() {
    // 正常用户误入该地址时直接回首页，避免空页面
    if (!this.mustChangePassword) {
      this.$router.replace('/')
    }
  }
}
</script>

<style scoped>
.force-change-page {
  min-height: 100vh;
}
</style>
