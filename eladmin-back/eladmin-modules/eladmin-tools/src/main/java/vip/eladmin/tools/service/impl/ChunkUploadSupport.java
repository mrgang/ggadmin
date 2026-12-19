package vip.eladmin.tools.service.impl;

import cn.hutool.core.util.IdUtil;
import vip.eladmin.common.api.ConfigApi;
import vip.eladmin.common.config.properties.FileProperties;
import vip.eladmin.common.constant.SysConfigKeys;
import vip.eladmin.common.exception.BadRequestException;
import vip.eladmin.common.utils.FileUtil;
import vip.eladmin.tools.model.ChunkUploadSession;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 分块上传公共支撑：分片大小/容量上限解析、会话目录、会话注册与生命周期、归属校验。
 */
public final class ChunkUploadSupport {

    /** 会话默认有效期：2 小时 */
    static final long SESSION_TTL_MS = 2L * 60 * 60 * 1000;

    /** 单片大小上限（MB），防止配置异常导致超大分片 */
    static final long MAX_CHUNK_SIZE_MB = 64L;

    /** 单个用户允许的活跃上传会话数上限 */
    static final int MAX_SESSIONS_PER_OWNER = 8;

    private ChunkUploadSupport() {
    }

    /** 解析单文件容量上限（MB）：配置文件默认 + 系统参数覆盖 */
    static long resolveMaxSizeMb(ConfigApi configApi, FileProperties properties) {
        long fallback = properties.getMaxSize() != null && properties.getMaxSize() > 0 ? properties.getMaxSize() : 100L;
        int configured = configApi.getInt(SysConfigKeys.FILE_MAX_SIZE, (int) fallback);
        return configured > 0 ? configured : fallback;
    }

    /** 解析单片大小（MB）：配置文件默认 + 系统参数覆盖，并收敛到合理上限 */
    static long resolveChunkSizeMb(ConfigApi configApi, FileProperties properties) {
        long fallback = properties.getChunkSize() != null && properties.getChunkSize() > 0 ? properties.getChunkSize() : 1L;
        int configured = configApi.getInt(SysConfigKeys.FILE_CHUNK_SIZE, (int) fallback);
        long resolved = configured > 0 ? configured : fallback;
        return Math.min(resolved, MAX_CHUNK_SIZE_MB);
    }

    /**
     * 初始化会话前限制同一用户的活跃会话数量，并顺带清理过期会话。
     * 计数与清理在同一个同步块内完成，避免并发绕过上限。
     */
    static void checkOwnerSessionLimit(Map<String, ChunkUploadSession> sessions, Long ownerUserId) {
        if (ownerUserId == null) {
            throw new BadRequestException("无法确定上传会话所属用户");
        }
        long now = System.currentTimeMillis();
        synchronized (sessions) {
            long active = 0;
            Iterator<Map.Entry<String, ChunkUploadSession>> iterator = sessions.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, ChunkUploadSession> entry = iterator.next();
                ChunkUploadSession session = entry.getValue();
                if (session == null || now - session.getLastAccessAt() > SESSION_TTL_MS) {
                    iterator.remove();
                } else if (ownerUserId.equals(session.getOwnerUserId())) {
                    active++;
                }
            }
            if (active >= MAX_SESSIONS_PER_OWNER) {
                throw new BadRequestException("同时进行的上传会话过多，请稍后再试");
            }
        }
    }

    /** 校验文件大小不超过上限 */
    static void checkSize(long maxSizeMb, long fileSizeBytes) {
        FileUtil.checkSize(maxSizeMb, fileSizeBytes);
    }

    /** 计算分片数量 */
    static int calculateTotalChunks(long fileSizeBytes, long chunkSizeBytes) {
        if (fileSizeBytes <= 0) {
            throw new BadRequestException("文件大小必须大于 0");
        }
        return (int) Math.max(1L, (fileSizeBytes + chunkSizeBytes - 1) / chunkSizeBytes);
    }

    /** 生成本地存储的分片临时目录：<根目录>/.chunk/<uploadId> */
    static Path tempDir(FileProperties properties, String uploadId) {
        Path root = Paths.get(properties.getPath().getPath()).toAbsolutePath().normalize();
        return root.resolve(".chunk").resolve(uploadId).normalize();
    }

    /**
     * 归属校验：会话必须存在、未过期且属于当前操作者，否则拒绝。
     */
    static ChunkUploadSession requireOwnedSession(Map<String, ChunkUploadSession> sessions,
                                                   String uploadId, Long ownerUserId) {
        ChunkUploadSession session = sessions.get(uploadId);
        if (session == null) {
            throw new BadRequestException("上传会话不存在或已过期");
        }
        if (System.currentTimeMillis() - session.getLastAccessAt() > SESSION_TTL_MS) {
            sessions.remove(uploadId);
            throw new BadRequestException("上传会话已过期");
        }
        if (ownerUserId == null || !ownerUserId.equals(session.getOwnerUserId())) {
            throw new BadRequestException("无权操作该上传会话");
        }
        session.touch();
        return session;
    }

    static void cleanupDir(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try (java.util.stream.Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (Exception ignored) {
                    // 清理失败不影响主流程
                }
            });
        } catch (Exception ignored) {
            // 清理失败不影响主流程
        }
    }
}
