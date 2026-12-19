package vip.eladmin.common.utils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 上传文件类型白名单：仅允许常见图片/文档/压缩包/音视频格式。
 *
 * <p>危险类型（可执行文件、脚本、配置文件、模板文件等）即使出现在白名单中也一律拒绝；
 * 实际校验以白名单为准，显式黑名单用于说明和防止后续误加。</p>
 */
public final class FileTypeWhitelist {

    /** 校验失败时的统一提示语 */
    public static final String INVALID_TYPE_MESSAGE = "不支持的文件类型，仅允许常见图片/文档/压缩包/音视频格式";

    /** 允许上传的扩展名（小写，不含点号） */
    public static final Set<String> ALLOWED_EXTENSIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            // 图片
            "png", "jpg", "jpeg", "gif", "bmp", "webp", "svg", "ico",
            // 文档
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv",
            // 压缩包
            "zip", "rar", "7z", "tar", "gz",
            // 音视频
            "mp3", "wav", "m4a", "mp4", "avi", "mov", "mkv", "webm"
    )));

    /** 明确禁止的扩展名（可用于浏览器/脚本解析的危险类型） */
    public static final Set<String> BLOCKED_EXTENSIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "html", "htm", "xhtml", "js", "jsp", "jspx", "php", "sh", "bat",
            "exe", "dll", "jar", "war", "yml", "yaml", "xml"
    )));

    private FileTypeWhitelist() {
    }

    /** 文件内容与扩展名不符时的提示语 */
    public static final String MAGIC_MISMATCH_MESSAGE = "文件内容与扩展名不符，已拒绝上传";

    /**
     * 各扩展名期望的文件头魔数（无可靠魔数的类型不出现在此表中，跳过校验）。
     * mp4/mov/m4a 的 "ftyp" 位于偏移 4，mp3 支持 ID3 头或帧同步字节，svg 为文本，均单独处理。
     */
    private static final Map<String, byte[]> MAGIC = buildMagicTable();

    private static Map<String, byte[]> buildMagicTable() {
        Map<String, byte[]> table = new HashMap<>();
        table.put("png", new byte[]{(byte) 0x89, 'P', 'N', 'G'});
        table.put("jpg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
        table.put("jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF});
        table.put("gif", "GIF8".getBytes(StandardCharsets.US_ASCII));
        table.put("bmp", "BM".getBytes(StandardCharsets.US_ASCII));
        table.put("webp", "RIFF".getBytes(StandardCharsets.US_ASCII));
        table.put("ico", new byte[]{0x00, 0x00, 0x01, 0x00});
        table.put("pdf", "%PDF".getBytes(StandardCharsets.US_ASCII));
        table.put("zip", "PK".getBytes(StandardCharsets.US_ASCII));
        table.put("docx", "PK".getBytes(StandardCharsets.US_ASCII));
        table.put("xlsx", "PK".getBytes(StandardCharsets.US_ASCII));
        table.put("pptx", "PK".getBytes(StandardCharsets.US_ASCII));
        table.put("rar", "Rar!".getBytes(StandardCharsets.US_ASCII));
        table.put("7z", new byte[]{0x37, 0x7A, (byte) 0xBC, (byte) 0xAF, 0x27, 0x1C});
        table.put("gz", new byte[]{(byte) 0x1F, (byte) 0x8B});
        table.put("mp3", "ID3".getBytes(StandardCharsets.US_ASCII));
        table.put("wav", "RIFF".getBytes(StandardCharsets.US_ASCII));
        table.put("avi", "RIFF".getBytes(StandardCharsets.US_ASCII));
        table.put("mkv", new byte[]{(byte) 0x1A, 'E', (byte) 0xDF, (byte) 0xA3});
        table.put("webm", new byte[]{(byte) 0x1A, 'E', (byte) 0xDF, (byte) 0xA3});
        return Collections.unmodifiableMap(table);
    }

    private static final Set<String> FTYP_AT_OFFSET_4 = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("mp4", "mov", "m4a")));

    /**
     * 校验文件头魔数与扩展名是否相符，防伪装后缀。仅对有可靠魔数的类型生效；
     * svg（文本）要求跳过 BOM/空白后以 '<' 开头；txt/csv/tar 等无魔数类型直接放行。
     *
     * @param fileName 原始文件名（决定期望的魔数）
     * @param in       文件内容流（只读取头部字节，不关闭流）
     * @throws IOException            读取失败
     * @throws IllegalArgumentException 内容与扩展名不符
     */
    public static void verifyMagic(String fileName, InputStream in) throws IOException {
        String extension = rawExtension(fileName);
        if (extension == null || in == null) {
            return;
        }
        byte[] head = in.readNBytes(16);
        if (head.length == 0) {
            return;
        }
        if (FTYP_AT_OFFSET_4.contains(extension)) {
            byte[] ftyp = "ftyp".getBytes(StandardCharsets.US_ASCII);
            if (head.length < 8 || !startsWithAt(head, 4, ftyp)) {
                throw new IllegalArgumentException(MAGIC_MISMATCH_MESSAGE);
            }
            return;
        }
        if ("mp3".equals(extension)) {
            boolean id3 = startsWithAt(head, 0, MAGIC.get("mp3"));
            boolean frameSync = head[0] == (byte) 0xFF && head.length > 1 && (head[1] & 0xE0) == 0xE0;
            if (!id3 && !frameSync) {
                throw new IllegalArgumentException(MAGIC_MISMATCH_MESSAGE);
            }
            return;
        }
        if ("svg".equals(extension)) {
            int start = 0;
            // 跳过 UTF-8 BOM
            if (head.length >= 3 && (head[0] & 0xFF) == 0xEF && (head[1] & 0xFF) == 0xBB && (head[2] & 0xFF) == 0xBF) {
                start = 3;
            }
            while (start < head.length && (head[start] == ' ' || head[start] == '\t'
                    || head[start] == '\r' || head[start] == '\n')) {
                start++;
            }
            if (start >= head.length || head[start] != '<') {
                throw new IllegalArgumentException(MAGIC_MISMATCH_MESSAGE);
            }
            return;
        }
        byte[] expected = MAGIC.get(extension);
        if (expected == null || startsWithAt(head, 0, expected)) {
            return;
        }
        throw new IllegalArgumentException(MAGIC_MISMATCH_MESSAGE);
    }

    private static boolean startsWithAt(byte[] data, int offset, byte[] prefix) {
        if (data.length - offset < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * 判断文件名扩展名是否在白名单内（大小写不敏感）。
     *
     * @param fileName 原始文件名
     * @return 允许返回 true；空值、无扩展名、危险类型或未知类型返回 false
     */
    public static boolean isAllowed(String fileName) {
        String extension = rawExtension(fileName);
        return extension != null && !BLOCKED_EXTENSIONS.contains(extension) && ALLOWED_EXTENSIONS.contains(extension);
    }

    /**
     * 返回文件名的小写扩展名（不含点号）。
     *
     * @param fileName 原始文件名
     * @return 小写扩展名
     * @throws IllegalArgumentException 文件名为空、无扩展名或类型不在白名单内
     */
    public static String safeExtension(String fileName) {
        String extension = rawExtension(fileName);
        if (extension == null || BLOCKED_EXTENSIONS.contains(extension) || !ALLOWED_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException(INVALID_TYPE_MESSAGE);
        }
        return extension;
    }

    /**
     * 校验文件名类型，不符合白名单时抛出带中文说明的异常。
     *
     * @param fileName 原始文件名
     * @throws IllegalArgumentException 类型不在白名单内
     */
    public static void validate(String fileName) {
        safeExtension(fileName);
    }

    /** 从最后一个点号后取扩展名；无点号、空值或空后缀返回 null。 */
    private static String rawExtension(String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) {
            return null;
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return null;
        }
        String extension = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        return extension.isEmpty() ? null : extension;
    }
}
