<template>
  <div class="app-container" style="padding: 8px 0;">
    <!--工具栏-->
    <div class="head-container">
      <div v-if="crud.props.searchToggle">
        <!-- 搜索 -->
        <el-input v-model="query.blurry" clearable size="small" placeholder="输入名称、后缀或上传人搜索" style="width: 240px;" class="filter-item" @keyup.enter="crud.toQuery" />
        <date-range-picker v-model="query.createTime" class="date-item" />
        <rrOperation />
      </div>
      <crudOperation :permission="permission">
        <!-- 新增 -->
        <template #left>
          <el-button
            v-permission="['storage:add']"
            class="filter-item"
            size="small"
            type="primary"
            plain
            icon="Upload"
            @click="crud.toAdd"
          >上传
          </el-button>
        </template>
      </crudOperation>
    </div>
    <!--表单组件-->
    <el-dialog append-to-body :close-on-click-modal="false" :before-close="crud.cancelCU" :model-value="crud.status.cu > 0" :title="crud.status.add ? '文件上传' : '编辑文件'" width="500px">
      <el-form ref="form" :model="form" :rules="crud.status.edit ? rules : {}" size="small" label-width="68px">
        <el-form-item label="文件名" prop="name">
          <el-input v-model="form.name" :placeholder="crud.status.add ? '留空则默认使用原文件名' : '请输入文件名'" clearable>
            <template v-if="crud.status.edit && editSuffix" #append>.{{ editSuffix }}</template>
          </el-input>
        </el-form-item>
        <!--   上传文件   -->
        <el-form-item v-if="crud.status.add" label="上传" style="margin-bottom: 0;">
          <el-upload
            ref="upload"
            class="storage-upload"
            :limit="1"
            :auto-upload="false"
            :on-change="handleFileChange"
          >
            <div class="eladmin-upload"><el-icon><UploadFilled /></el-icon> 添加文件</div>
            <template #tip>
              <div class="el-upload__tip">分片上传，单文件不超过 100MB，单片默认 1MB</div>
            </template>
          </el-upload>
          <el-progress v-if="uploading" :percentage="uploadPercent" style="margin-top: 8px;" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button link @click="crud.cancelCU">取消</el-button>
          <el-button v-if="crud.status.add" :loading="loading" type="primary" @click="upload">确认</el-button>
          <el-button v-else :loading="crud.status.cu === 2" type="primary" @click="crud.submitCU">确认</el-button>
        </div>
      </template>
    </el-dialog>
    <!--表格渲染-->
    <el-table ref="table" v-loading="crud.loading" :data="crud.data" style="width: 100%;" @selection-change="crud.selectionChangeHandler">
      <el-table-column type="selection" width="48" />
      <el-table-column type="index" :index="crud.getRowIndex" label="序号" width="70" />
      <el-table-column prop="name" :show-overflow-tooltip="true" min-width="200" label="文件名">
        <template #default="scope">
          <span class="storage-file-link" @click="openFile(scope.row)">{{ formatFileName(scope.row) }}</span>
        </template>
      </el-table-column>
      <el-table-column :show-overflow-tooltip="true" prop="type" min-width="110" label="文件分类" />
      <el-table-column :show-overflow-tooltip="true" prop="sizeText" min-width="120" label="文件大小" />
      <el-table-column :show-overflow-tooltip="true" prop="createBy" :formatter="row => row.createBy || '-'" min-width="130" label="上传人" />
      <el-table-column :show-overflow-tooltip="true" prop="createTime" width="180" label="上传时间" />
      <el-table-column v-if="checkPer(['storage:list', 'storage:edit', 'storage:del'])" label="操作" width="208" align="center" fixed="right">
        <template #default="scope">
          <udOperation :data="scope.row" :permission="permission">
            <template #left>
              <el-button
                v-permission="['storage:list']"
                size="small"
                link
                icon="Download"
                @click.stop="downloadFile(scope.row)"
              >下载</el-button>
            </template>
          </udOperation>
        </template>
      </el-table-column>
    </el-table>
    <!--分页组件-->
    <pagination />
  </div>
</template>

<script>
import { useApiStore } from '@/store/modules/api'
import crudFile from '@/api/tools/localStorage'
import { chunkUpload } from '@/utils/chunkUpload'
import CRUD, { presenter, header, form, crud } from '@crud/crud'
import rrOperation from '@crud/RR.operation'
import crudOperation from '@crud/CRUD.operation'
import udOperation from '@crud/UD.operation'
import pagination from '@crud/Pagination'
import DateRangePicker from '@/components/DateRangePicker'
import { openStorageFile, saveStorageBlob } from '@/utils'

const defaultForm = { id: null, name: '' }
export default {
  components: { pagination, crudOperation, rrOperation, udOperation, DateRangePicker },
  cruds() {
    return CRUD({ title: '文件', url: 'api/localStorage', crudMethod: { ...crudFile }})
  },
  mixins: [presenter(), header(), form(defaultForm), crud()],
  data() {
    return {
      delAllLoading: false,
      loading: false,
      uploading: false,
      uploadPercent: 0,
      selectedFile: null,
      editSuffix: '',
      permission: {
        edit: ['storage:edit'],
        del: ['storage:del']
      },
      rules: {
        name: [
          { required: true, validator: this.validateName, trigger: 'blur' }
        ]
      }
    }
  },
  computed: {
    fileUploadApi() {
      return useApiStore().fileUploadApi
    },
    uploadAction() {
      const name = this.form.name ? this.form.name.trim() : ''
      return this.fileUploadApi + (name ? '?name=' + encodeURIComponent(name) : '')
    }
  },
  created() {
    this.crud.optShow.add = false
  },
  methods: {
    [CRUD.HOOK.beforeToAdd]() {
      this.editSuffix = ''
    },
    [CRUD.HOOK.beforeToEdit](crud, form) {
      this.editSuffix = form.suffix || ''
      form.name = this.stripSuffix(form.name, this.editSuffix)
      Object.keys(form).forEach(key => {
        if (key !== 'id' && key !== 'name') {
          delete form[key]
        }
      })
    },
    [CRUD.HOOK.beforeSubmit]() {
      const trimmed = this.form.name ? this.form.name.trim() : ''
      const baseName = this.stripSuffix(trimmed, this.editSuffix)
      this.form.name = this.editSuffix ? baseName + '.' + this.editSuffix : baseName
    },
    [CRUD.HOOK.afterEditError]() {
      this.form.name = this.stripSuffix(this.form.name, this.editSuffix)
    },
    stripSuffix(name, suffix) {
      if (!name || !suffix) {
        return name || ''
      }
      const ext = '.' + suffix.toLowerCase()
      return name.toLowerCase().endsWith(ext) ? name.slice(0, name.length - ext.length) : name
    },
    validateName(rule, value, callback) {
      const trimmed = value ? value.trim() : ''
      if (!trimmed) {
        callback(new Error('请输入文件名'))
        return
      }
      if (trimmed.indexOf('/') >= 0 || trimmed.indexOf('\\') >= 0) {
        callback(new Error('文件名不能包含路径分隔符'))
        return
      }
      const baseName = this.stripSuffix(trimmed, this.editSuffix)
      if (!baseName) {
        callback(new Error('请输入文件名'))
        return
      }
      const fullName = this.editSuffix ? baseName + '.' + this.editSuffix : baseName
      if (fullName.length > 255) {
        callback(new Error('文件名最多 255 个字符'))
        return
      }
      callback()
    },
    formatFileName(row) {
      if (!row || !row.name) {
        return '-'
      }
      if (!row.suffix) {
        return row.name
      }
      const ext = '.' + row.suffix.toLowerCase()
      return row.name.toLowerCase().endsWith(ext) ? row.name : row.name + '.' + row.suffix
    },
    // 点击文件名：可预览则预览，否则下载
    openFile(row) {
      openStorageFile(row, crudFile, this.formatFileName(row))
    },
    // 下载文件
    downloadFile(row) {
      if (!row || !row.id) {
        return
      }
      crudFile.download(row.id).then(res => {
        saveStorageBlob(res, this.formatFileName(row))
      }).catch(() => {})
    },
    // 选择文件（仅记录，不自动上传）
    handleFileChange(file) {
      this.selectedFile = file.raw || file
    },
    // 分片上传文件
    upload() {
      if (!this.selectedFile) {
        this.$message.error('请先选择文件')
        return
      }
      const file = this.selectedFile
      if (file.size / 1024 / 1024 > 100) {
        this.$message.error('上传文件大小不能超过 100MB!')
        return
      }
      this.loading = true
      this.uploading = true
      this.uploadPercent = 0
      const customName = (this.form.name || '').trim()
      chunkUpload({
        file,
        fileName: file.name,
        customName,
        api: crudFile,
        onProgress: p => { this.uploadPercent = p }
      }).then(() => {
        this.finishUpload()
      }).catch(err => {
        const msg = (err && err.response && err.response.data && err.response.data.message)
          || (err && err.message) || '上传失败'
        this.$notify({ title: '', message: msg, type: 'error', duration: 5000 })
      }).finally(() => {
        this.loading = false
        this.uploading = false
      })
    },
    finishUpload() {
      this.crud.notify('上传成功', CRUD.NOTIFICATION_TYPE.SUCCESS)
      this.selectedFile = null
      if (this.$refs.upload) {
        this.$refs.upload.clearFiles()
      }
      this.crud.status.add = CRUD.STATUS.NORMAL
      this.crud.resetForm()
      this.crud.toQuery()
    }
  }
}
</script>

<style scoped>
 .storage-file-link {
    color: var(--theme-color, #1677ff);
    font-size: 13px;
    cursor: pointer;
  }
 .storage-file-link:hover {
    opacity: 0.85;
  }
 .storage-upload :deep(.el-upload) {
    width: 100%;
  }
 .storage-upload .eladmin-upload {
    width: 100%;
  }
</style>
