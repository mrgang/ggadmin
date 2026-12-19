/*
 *  Copyright 2019-2025 Zheng Jie
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package vip.eladmin.tools.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import vip.eladmin.common.api.ConfigApi;
import vip.eladmin.common.config.properties.FileProperties;
import vip.eladmin.common.constant.SysConfigKeys;
import vip.eladmin.common.exception.BadRequestException;
import vip.eladmin.tools.model.entity.LocalStorage;
import vip.eladmin.tools.model.req.LocalStorageUpdateReq;
import vip.eladmin.tools.model.resp.LocalStorageExportVo;
import vip.eladmin.tools.model.resp.LocalStorageVo;
import vip.eladmin.tools.model.query.LocalStorageQueryCriteria;
import vip.eladmin.common.utils.ExcelUtil;
import vip.eladmin.common.utils.FileUtil;
import vip.eladmin.common.model.PageResult;
import vip.eladmin.common.utils.PageUtil;
import vip.eladmin.common.utils.QueryHelp;
import vip.eladmin.common.utils.StringUtils;
import vip.eladmin.common.utils.ValidationUtil;
import vip.eladmin.tools.repository.LocalStorageRepository;
import vip.eladmin.tools.service.LocalStorageService;
import vip.eladmin.common.utils.FileTypeWhitelist;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.io.File;
import java.io.InputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
* @author Zheng Jie
* @date 2019-09-05
*/
@Slf4j
@Service
@RequiredArgsConstructor
public class LocalStorageServiceImpl implements LocalStorageService {

    private final LocalStorageRepository localStorageRepository;
    private final FileProperties properties;
    private final ConfigApi configApi;

    @Override
    public PageResult<LocalStorageVo> queryAll(LocalStorageQueryCriteria criteria, Pageable pageable){
        Page<LocalStorage> page = localStorageRepository.findAll((root, criteriaQuery, criteriaBuilder) -> QueryHelp.getPredicate(root,criteria,criteriaBuilder),pageable);
        return PageUtil.toPage(page.map(LocalStorageVo::from));
    }

    @Override
    public List<LocalStorageVo> queryAll(LocalStorageQueryCriteria criteria){
        return LocalStorageVo.fromList(localStorageRepository.findAll((root, criteriaQuery, criteriaBuilder) -> QueryHelp.getPredicate(root,criteria,criteriaBuilder)));
    }

    @Override
    public LocalStorageVo findById(Long id){
        LocalStorage localStorage = localStorageRepository.findById(id).orElseGet(LocalStorage::new);
        ValidationUtil.isNull(localStorage.getId(),"本地存储记录","id",id);
        return LocalStorageVo.from(localStorage);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LocalStorageVo create(String name, MultipartFile multipartFile) {
        long fallbackMaxSize = properties.getMaxSize() != null && properties.getMaxSize() > 0 ? properties.getMaxSize() : 100L;
        int configuredMaxSize = configApi.getInt(SysConfigKeys.FILE_MAX_SIZE, (int) fallbackMaxSize);
        long maxSize = configuredMaxSize > 0 ? configuredMaxSize : fallbackMaxSize;
        FileUtil.checkSize(maxSize, multipartFile.getSize());
        String originalFilename = multipartFile.getOriginalFilename();
        // 上传入口统一校验文件类型，拒绝脚本/可执行文件等危险后缀，并校验魔数防伪装后缀
        try (InputStream head = multipartFile.getInputStream()) {
            FileTypeWhitelist.validate(originalFilename);
            FileTypeWhitelist.verifyMagic(originalFilename, head);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        } catch (IOException e) {
            throw new BadRequestException("无法读取上传文件内容");
        }
        String suffix = FileUtil.getUploadExtension(originalFilename).toLowerCase(Locale.ROOT);
        String type = FileUtil.getFileType(suffix);
        String mimeType = StorageSupport.resolveMimeType(originalFilename, multipartFile.getContentType());
        String displayName = StorageSupport.resolveCreateDisplayName(name, originalFilename, suffix);
        File file = FileUtil.upload(multipartFile, properties.getPath().getPath(), type);
        try {
            if (StringUtils.isBlank(displayName)) {
                displayName = file.getName();
            }
            if (displayName.length() > StorageSupport.MAX_NAME_LENGTH) {
                throw new BadRequestException("文件名最多 255 个字符");
            }
            String relativePath = type + "/" + file.getName();
            LocalStorage localStorage = new LocalStorage(
                    displayName,
                    suffix,
                    type,
                    mimeType,
                    multipartFile.getSize(),
                    relativePath
            );
            return LocalStorageVo.from(localStorageRepository.save(localStorage));
        }catch (Exception e){
            FileUtil.del(file);
            throw e;
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(LocalStorageUpdateReq resources) {
        if (resources.getId() == null) {
            throw new BadRequestException("文件记录不存在");
        }
        LocalStorage localStorage = localStorageRepository.findById(resources.getId()).orElse(null);
        if (localStorage == null) {
            throw new BadRequestException("文件记录不存在");
        }
        String finalName = StorageSupport.normalizeUpdatedName(resources.getName(), localStorage.getSuffix());
        localStorage.setName(finalName);
        localStorageRepository.save(localStorage);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteAll(Long[] ids) {
        if (ids == null || ids.length == 0) {
            return;
        }
        List<LocalStorage> records = localStorageRepository.findAllById(Arrays.asList(ids));
        List<Path> files = new ArrayList<>();
        try {
            Path rootDir = Paths.get(properties.getPath().getPath()).toAbsolutePath().normalize();
            for (LocalStorage storage : records) {
                Path realFile = resolveManagedFile(rootDir, storage.getPath(), "删除");
                if (realFile != null) {
                    files.add(realFile);
                }
            }
            for (Path file : files) {
                Files.deleteIfExists(file);
            }
        } catch (IOException | InvalidPathException e) {
            log.warn("删除本地存储文件失败", e);
            throw new BadRequestException("删除文件失败");
        }
        for (LocalStorage storage : records) {
            localStorageRepository.delete(storage);
        }
    }

    @Override
    public void download(List<LocalStorageVo> queryAll, HttpServletResponse response) throws IOException {
        List<LocalStorageExportVo> list = new ArrayList<>();
        for (LocalStorageVo localStorage : queryAll) {
            LocalStorageExportVo vo = new LocalStorageExportVo();
            vo.setName(StorageSupport.formatDisplayName(localStorage.getName(), localStorage.getSuffix()));
            vo.setType(localStorage.getType());
            vo.setSizeText(localStorage.getSizeText());
            vo.setCreateBy(localStorage.getCreateBy());
            vo.setCreateTime(localStorage.getCreateTime());
            list.add(vo);
        }
        ExcelUtil.exportExcel(list, LocalStorageExportVo.class, response);
    }

    @Override
    public void downloadFile(Long id, HttpServletRequest request, HttpServletResponse response) throws IOException {
        writeFile(id, response, false);
    }

    @Override
    public void previewFile(Long id, HttpServletRequest request, HttpServletResponse response) throws IOException {
        writeFile(id, response, true);
    }

    private void writeFile(Long id, HttpServletResponse response, boolean preview) throws IOException {
        if (id == null) {
            throw new BadRequestException("文件不存在或已被删除");
        }
        LocalStorage storage = localStorageRepository.findById(id).orElse(null);
        if (storage == null || StringUtils.isBlank(storage.getPath())) {
            throw new BadRequestException("文件不存在或已被删除");
        }
        Path realFile;
        try {
            Path rootDir = Paths.get(properties.getPath().getPath()).toAbsolutePath().normalize();
            realFile = resolveManagedFile(rootDir, storage.getPath(), preview ? "预览" : "下载");
        } catch (InvalidPathException e) {
            throw new BadRequestException("文件路径不合法");
        }
        if (realFile == null) {
            throw new BadRequestException("文件不存在或已被删除");
        }
        String fileName = StorageSupport.formatDisplayName(storage.getName(), storage.getSuffix());
        if (StringUtils.isBlank(fileName)) {
            fileName = realFile.getFileName().toString();
        }
        String encodedName = URLEncoder.encode(fileName, "UTF-8").replaceAll("\\+", "%20");
        String previewType = preview ? StorageSupport.resolvePreviewContentType(fileName, storage.getMimeType()) : null;
        response.setCharacterEncoding("UTF-8");
        // 仅安全类型内联预览；其余（含 html/svg 等可渲染内容）强制附件，避免存储型 XSS
        response.setContentType(previewType == null ? "application/octet-stream" : previewType);
        response.setHeader("Content-Disposition",
                (previewType == null ? "attachment" : "inline") + "; filename*=UTF-8''" + encodedName);
        response.setHeader("Access-Control-Expose-Headers", "Content-Disposition");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setContentLengthLong(Files.size(realFile));
        Files.copy(realFile, response.getOutputStream());
        response.flushBuffer();
    }

    private Path resolveManagedFile(Path rootDir, String storagePath, String action) throws IOException {
        if (StringUtils.isBlank(storagePath)) {
            return null;
        }
        Path rawPath = Paths.get(storagePath);
        Path stored = rawPath.isAbsolute() ? rawPath.normalize() : rootDir.resolve(rawPath).normalize();
        if (!rawPath.isAbsolute() && !stored.startsWith(rootDir)) {
            throw new BadRequestException("只能" + action + "本地存储目录内的普通文件");
        }
        if (Files.notExists(stored, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        Path realRoot = rootDir.toRealPath();
        Path realFile = stored.toRealPath();
        if (!realFile.startsWith(realRoot) || !Files.isRegularFile(stored, LinkOption.NOFOLLOW_LINKS)) {
            throw new BadRequestException("只能" + action + "本地存储目录内的普通文件");
        }
        return realFile;
    }
}
