<template>
  <div style="display: inline-block">
    <el-dialog v-model="dialog" :close-on-click-modal="false" :close-on-press-escape="!force" :show-close="!force" :before-close="cancel" :title="title" append-to-body width="460px">
      <el-form ref="form" :model="form" :rules="rules" size="small" label-width="84px">
        <el-form-item label="旧密码" prop="oldPass">
          <el-input v-model="form.oldPass" type="password" show-password autocomplete="current-password" placeholder="请输入当前密码" style="width: 100%;" />
        </el-form-item>
        <el-form-item label="新密码" prop="newPass">
          <el-input v-model="form.newPass" type="password" show-password autocomplete="new-password" placeholder="至少12位，含大小写字母/数字/特殊字符" style="width: 100%;" />
        </el-form-item>
        <el-form-item label="确认密码" prop="confirmPass">
          <el-input v-model="form.confirmPass" type="password" show-password autocomplete="new-password" placeholder="请再次输入新密码" style="width: 100%;" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button v-if="!force" link @click="cancel">取消</el-button>
          <el-button :loading="loading" type="primary" @click="doSubmit">确认</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script>
import { useUserStore } from '@/store'
import { updatePass } from '@/api/system/user'
export default {
  props: {
    // 首次登录强制改密：不允许取消或关闭
    force: { type: Boolean, default: false }
  },
  data() {
    const validateStrong = (rule, value, callback) => {
      if (!value) {
        callback(new Error('请输入新密码'))
        return
      }
      if (value.length < 12) {
        callback(new Error('密码长度至少 12 位'))
        return
      }
      if (new TextEncoder().encode(value).length > 72) {
        callback(new Error('密码不能超过 72 个 UTF-8 字节'))
        return
      }
      if (/\s/.test(value)) {
        callback(new Error('密码不能包含空白字符'))
        return
      }
      if (!/[A-Z]/.test(value) || !/[a-z]/.test(value) || !/[0-9]/.test(value) || !/[^A-Za-z0-9]/.test(value)) {
        callback(new Error('密码必须同时包含大写字母、小写字母、数字和特殊字符'))
        return
      }
      const weak = ['123456', 'password', 'admin123', 'abc123', '111111', 'qwerty']
      if (weak.includes(value.toLowerCase())) {
        callback(new Error('密码属于弱口令，请更换'))
        return
      }
      const username = (this.userInfo && this.userInfo.username) || ''
      if (username.length >= 3 && value.toLowerCase().includes(username.toLowerCase())) {
        callback(new Error('密码不能包含当前用户名'))
        return
      }
      callback()
    }
    const confirmPass = (rule, value, callback) => {
      if (value) {
        if (this.form.newPass !== value) {
          callback(new Error('两次输入的密码不一致'))
        } else {
          callback()
        }
      } else {
        callback(new Error('请再次输入密码'))
      }
    }
    return {
      loading: false,
      dialog: false,
      title: '修改密码',
      form: { oldPass: '', newPass: '', confirmPass: '' },
      rules: {
        oldPass: [
          { required: true, message: '请输入旧密码', trigger: 'blur' }
        ],
        newPass: [
          { required: true, validator: validateStrong, trigger: 'blur' }
        ],
        confirmPass: [
          { required: true, validator: confirmPass, trigger: 'blur' }
        ]
      }
    }
  },
  computed: {
    userInfo() {
      return useUserStore().user || {}
    }
  },
  mounted() {
    // 强制改密模式下自动弹出，用户无法跳过
    if (this.force) {
      this.dialog = true
    }
  },
  methods: {
    cancel() {
      if (this.force) {
        return
      }
      this.resetForm()
    },
    doSubmit() {
      this.$refs['form'].validate((valid) => {
        if (valid) {
          this.loading = true
          updatePass(this.form).then(() => {
            // 密码已修改，解除强制改密限制
            useUserStore().clearMustChangePassword()
            this.resetForm()
            this.$notify({
              title: '密码修改成功，请重新登录',
              type: 'success',
              duration: 1500
            })
            setTimeout(() => {
              useUserStore().LogOut().catch(() => {}).finally(() => {
                location.reload() // 重新实例化 vue-router 对象
              })
            }, 1500)
          }).catch(() => {
            this.loading = false
          })
        } else {
          return false
        }
      })
    },
    resetForm() {
      this.loading = false
      this.dialog = false
      if (this.$refs['form']) {
        this.$refs['form'].resetFields()
      }
      this.form = { oldPass: '', newPass: '', confirmPass: '' }
    }
  }
}
</script>

<style scoped>
</style>
