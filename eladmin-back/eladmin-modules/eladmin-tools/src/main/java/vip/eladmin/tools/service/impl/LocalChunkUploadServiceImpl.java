package vip.eladmin.tools.service.impl;

import cn.hutool.core.util.IdUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import vip.eladmin.common.api.ConfigApi;
import vip.eladmin.common.config.properties.FileProperties;
import vip.eladmin.common.exception.BadRequestException;
import vip.eladmin.common.utils.FileUtil;
import vip.eladmin.common.utils.StringUtils;
import vip.eladmin.tools.model.ChunkUploadSession;
import vip.eladmin.tools.model.entity.LocalStorage;
import vip.eladmin.tools.model.req.ChunkUploadInitReq;
import vip.eladmin.tools.model.resp.ChunkUploadInitResp;
import vip.eladmin.tools.model.resp.LocalStorageVo;
import vip.eladmin.tools.model.resp.UploadConfigVo;
import vip.eladmin.tools.repository.LocalStorageRepository;
import vip.eladmin.tools.service.LocalChunkUploadService;
import vip.eladmin.common.utils.FileTypeWhitelist;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本地存储分块上传实现。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LocalChunkUploadServiceImpl implements LocalChunkUploadService {

    private final LocalStorageRepository localStorageRepository;
    private final FileProperties properties;
    private final ConfigApi configApi;

    private final Map<String, ChunkUploadSession> sessions = new ConcurrentHashMap<>();

    @Override
    public UploadConfigVo uploadConfig() {
        return new UploadConfigVo(
                ChunkUploadSupport.resolveMaxSizeMb(configApi, properties),
                ChunkUploadSupport.resolveChunkSizeMb(configApi, properties));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ChunkUploadInitResp init(ChunkUploadInitReq req, Long ownerUserId) {
        String fileName = StorageSupport.extractOriginalFileName(req.getFileName());
        if (StringUtils.isBlank(fileName)) {
            throw new BadRequestException("文件名不能为空");
        }
        if (fileName.length() > StorageSupport.MAX_NAME_LENGTH) {
            throw new BadRequestException("文件名最多 255 个字符");
        }
        long maxSizeMb = ChunkUploadSupport.resolveMaxSizeMb(configApi, properties);
        ChunkUploadSupport.checkSize(maxSizeMb, req.getFileSize());
        // 限制同一用户的活跃分片会话数量，避免资源耗尽
        ChunkUploadSupport.checkOwnerSessionLimit(sessions, ownerUserId);

        long chunkSizeMb = ChunkUploadSupport.resolveChunkSizeMb(configApi, properties);
        long chunkSizeBytes = chunkSizeMb * 1024L * 1024L;
        int totalChunks = ChunkUploadSupport.calculateTotalChunks(req.getFileSize(), chunkSizeBytes);

        String uploadId = IdUtil.simpleUUID();
        ChunkUploadSession session = new ChunkUploadSession();
        session.setUploadId(uploadId);
        session.setOwnerUserId(ownerUserId);
        session.setFileName(fileName);
        session.setCustomName(req.getCustomName());
        session.setFileSize(req.getFileSize());
        session.setChunkSize(chunkSizeMb);
        session.setTotalChunks(totalChunks);
        sessions.put(uploadId, session);
        try {
            Files.createDirectories(ChunkUploadSupport.tempDir(properties, uploadId));
        } catch (Exception e) {
            sessions.remove(uploadId);
            throw new BadRequestException("创建上传会话失败");
        }
        return new ChunkUploadInitResp(uploadId, chunkSizeMb, totalChunks);
    }

    @Override
    public void uploadPart(String uploadId, int index, MultipartFile part, Long ownerUserId) {
        ChunkUploadSession session = ChunkUploadSupport.requireOwnedSession(sessions, uploadId, ownerUserId);
        if (index < 0 || index >= session.getTotalChunks()) {
            throw new BadRequestException("分片序号超出范围");
        }
        long chunkSizeBytes = session.getChunkSize() * 1024L * 1024L;
        if (part.getSize() > chunkSizeBytes) {
            throw new BadRequestException("分片大小超限");
        }
        if (index == 0) {
            // 首片携带文件头：校验魔数与扩展名相符，防伪装后缀
            try (InputStream head = part.getInputStream()) {
                FileTypeWhitelist.verifyMagic(session.getFileName(), head);
            } catch (IllegalArgumentException e) {
                throw new BadRequestException(e.getMessage());
            } catch (IOException e) {
                throw new BadRequestException("无法读取分片内容");
            }
        }
        Path dir = ChunkUploadSupport.tempDir(properties, uploadId);
        try {
            Files.createDirectories(dir);
            Path partFile = dir.resolve(index + ".part");
            try (InputStream in = part.getInputStream();
                 OutputStream out = Files.newOutputStream(partFile, StandardOpenOption.CREATE,
                         StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                }
            }
            session.getParts().put(index, true);
        } catch (Exception e) {
            throw new BadRequestException("上传分片失败: " + e.getMessage());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public LocalStorageVo complete(String uploadId, Long ownerUserId) {
        ChunkUploadSession session = ChunkUploadSupport.requireOwnedSession(sessions, uploadId, ownerUserId);
        // 合并前再次校验文件类型，拒绝脚本/可执行文件等危险后缀
        try {
            FileTypeWhitelist.validate(session.getFileName());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        }
        int total = session.getTotalChunks();
        for (int i = 0; i < total; i++) {
            if (!session.getParts().containsKey(i)) {
                throw new BadRequestException("分片 " + i + " 尚未上传，无法完成合并");
            }
        }
        Path dir = ChunkUploadSupport.tempDir(properties, uploadId);
        Path merged = dir.resolve("merged.bin");
        try {
            try (OutputStream out = Files.newOutputStream(merged, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                for (int i = 0; i < total; i++) {
                    Files.copy(dir.resolve(i + ".part"), out);
                }
            }
            long mergedSize = Files.size(merged);
            if (mergedSize != session.getFileSize()) {
                throw new BadRequestException("合并后文件大小与初始化信息不一致");
            }

            String fileName = session.getFileName();
            String suffix = FileUtil.getUploadExtension(fileName).toLowerCase(Locale.ROOT);
            String type = FileUtil.getFileType(suffix);
            String mimeType = StorageSupport.resolveMimeType(fileName, null);
            String displayName = StorageSupport.resolveCreateDisplayName(session.getCustomName(), fileName, suffix);
            if (StringUtils.isBlank(displayName)) {
                displayName = fileName;
            }
            if (displayName.length() > StorageSupport.MAX_NAME_LENGTH) {
                throw new BadRequestException("文件名最多 255 个字符");
            }

            // 将合并后的文件移入正式存储目录
            Path destDir = java.nio.file.Paths.get(properties.getPath().getPath()).toAbsolutePath().normalize().resolve(type);
            Files.createDirectories(destDir);
            String storedName = IdUtil.simpleUUID() + (StringUtils.isBlank(suffix) ? "" : "." + suffix);
            Path dest = destDir.resolve(storedName);
            Files.move(merged, dest);

            LocalStorage storage = new LocalStorage(displayName, suffix, type, mimeType, mergedSize,
                    type + "/" + storedName);
            LocalStorageVo vo = LocalStorageVo.from(localStorageRepository.save(storage));
            sessions.remove(uploadId);
            ChunkUploadSupport.cleanupDir(dir);
            return vo;
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestException("合并分片失败: " + e.getMessage());
        }
    }

    @Override
    public void abort(String uploadId, Long ownerUserId) {
        ChunkUploadSession session = ChunkUploadSupport.requireOwnedSession(sessions, uploadId, ownerUserId);
        sessions.remove(uploadId);
        ChunkUploadSupport.cleanupDir(ChunkUploadSupport.tempDir(properties, session.getUploadId()));
    }
}
