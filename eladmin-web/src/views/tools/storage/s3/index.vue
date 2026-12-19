<template>
  <div class="app-container" style="padding: 8px 0;">
    <!-- 工具栏 -->
    <div class="head-container">
      <div v-if="crud.props.searchToggle">
        <!-- 搜索 -->
        <el-input v-model="query.blurry" clearable size="small" placeholder="输入名称、存储桶或上传人搜索" style="width: 240px;" class="filter-item" @keyup.enter="crud.toQuery" />
        <date-range-picker v-model="query.createTime" class="date-item" />
        <rrOperation />
      </div>
      <crudOperation :permission="permission">
        <template #left>
          <!-- 上传 -->
          <el-button v-permission="['storage:add']" class="filter-item" size="small" type="primary" plain icon="Upload" @click="dialog = true">上传</el-button>
        </template>
      </crudOperation>
      <!-- 文件上传 -->
      <el-dialog v-model="dialog" :close-on-click-modal="false" title="文件上传" append-to-body width="500px" @close="doSubmit">
        <el-upload
          v-model:file-list="fileList"
          :before-remove="handleBeforeRemove"
          :http-request="handleChunkRequest"
          class="upload-demo"
          multiple
        >
          <el-button size="small" type="primary">点击上传</el-button>
          <template #tip>
            <div style="display: block;" class="el-upload__tip">分片上传，请勿上传违法文件，单文件大小受系统上限限制</div>
          </template>
        </el-upload>
        <template #footer>
          <div class="dialog-footer">
            <el-button type="primary" @click="doSubmit">确认</el-button>
          </div>
        </template>
      </el-dialog>
      <!-- 编辑文件 -->
      <el-dialog append-to-body :close-on-click-modal="false" :before-close="crud.cancelCU" :model-value="crud.status.edit > 0" title="编辑文件" width="500px">
        <el-form ref="form" :model="form" :rules="rules" size="small" label-width="68px">
          <el-form-item label="文件名" prop="name">
            <el-input v-model="form.name" placeholder="请输入文件名" clearable>
              <template v-if="editSuffix" #append>.{{ editSuffix }}</template>
            </el-input>
          </el-form-item>
        </el-form>
        <template #footer>
          <div class="dialog-footer">
            <el-button link @click="crud.cancelCU">取消</el-button>
            <el-button :loading="crud.status.cu === 2" type="primary" @click="crud.submitCU">确认</el-button>
          </div>
        </template>
      </el-dialog>
      <!--表格渲染-->
      <el-table ref="table" v-loading="crud.loading" :data="crud.data" style="width: 100%;" @selection-change="crud.selectionChangeHandler">
        <el-table-column type="selection" width="48" />
        <el-table-column type="index" :index="crud.getRowIndex" label="序号" width="70" />
        <el-table-column prop="name" :show-overflow-tooltip="true" min-width="220" label="文件名">
          <template #default="scope">
            <span class="storage-file-link" @click="openFile(scope.row)">{{ formatFileName(scope.row) }}</span>
          </template>
        </el-table-column>
        <el-table-column :show-overflow-tooltip="true" prop="bucket" :formatter="row => row.bucket || '-'" min-width="130" label="存储桶" />
        <el-table-column :show-overflow-tooltip="true" prop="type" min-width="100" label="文件分类" />
        <el-table-column :show-overflow-tooltip="true" prop="sizeText" min-width="110" label="文件大小" />
        <el-table-column :show-overflow-tooltip="true" prop="createBy" :formatter="row => row.createBy || '-'" min-width="110" label="上传人" />
        <el-table-column :show-overflow-tooltip="true" prop="createTime" width="180" label="上传时间" />
        <el-table-column v-if="checkPer(['storage:list', 'storage:edit', 'storage:del'])" label="操作" width="208" align="center" fixed="right">
          <template #default="scope">
            <udOperation :data="scope.row" :permission="permission" msg="确定删除这个文件吗？">
              <template #left>
                <el-button
                  v-permission="['storage:list']"
                  size="small"
                  link
                  icon="Download"
                  @click.stop="download(scope.row)"
                >下载</el-button>
              </template>
            </udOperation>
          </template>
        </el-table-column>
      </el-table>
      <!--分页组件-->
      <pagination />
    </div>
  </div>
</template>

<script>
import s3Storage from '@/api/tools/s3Storage'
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
    return CRUD({ title: '对象存储', url: 'api/s3Storage', crudMethod: { ...s3Storage }})
  },
  mixins: [presenter(), header(), form(defaultForm), crud()],
  data() {
    return {
      permission: {
        edit: ['storage:edit'],
        del: ['storage:del']
      },
      editSuffix: '',
      dialog: false,
      fileList: [],
      files: [],
      rules: {
        name: [
          { required: true, validator: this.validateName, trigger: 'blur' }
        ]
      }
    }
  },
  computed: {},
  created() {
    this.crud.optShow.add = false
  },
  methods: {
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
    handleChunkRequest({ file, onProgress }) {
      return chunkUpload({
        file,
        fileName: file.name,
        customName: '',
        api: s3Storage,
        onProgress: percent => {
          if (typeof onProgress === 'function') {
            onProgress({ percent })
          }
        }
      }).then(response => {
        if (response && response.id) {
          this.files.push({ uid: file.uid, id: response.id })
        }
        return response
      })
    },
    handleBeforeRemove(file, fileList) {
      for (let i = 0; i < this.files.length; i++) {
        if (this.files[i].uid === file.uid) {
          s3Storage.del([this.files[i].id]).then(() => {})
          return true
        }
      }
    },
    // 刷新列表数据
    doSubmit() {
      this.fileList = []
      this.files = []
      this.dialog = false
      this.crud.toQuery()
    },
    // 监听上传失败
    handleError(e, file, fileList) {
      let msg = '上传失败'
      try {
        const parsed = JSON.parse(e.message)
        if (parsed && parsed.message) {
          msg = parsed.message
        }
      } catch (err) {
        // 保持默认错误提示
      }
      this.crud.notify(msg, CRUD.NOTIFICATION_TYPE.ERROR)
    },
    // 点击文件名：可预览则预览，否则下载
    openFile(row) {
      openStorageFile(row, s3Storage, this.formatFileName(row))
    },
    // 下载文件
    download(row) {
      const id = typeof row === 'object' ? row && row.id : row
      if (!id) {
        return
      }
      const name = typeof row === 'object' ? this.formatFileName(row) : ''
      s3Storage.download(id).then(res => {
        saveStorageBlob(res, name)
      }).catch(() => {})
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
</style>
