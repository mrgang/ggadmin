package vip.eladmin.common.utils;

import vip.eladmin.common.exception.BadRequestException;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 口令强度策略（等保向）。
 *
 * <p>规则：至少 12 位、不超过 72 个 UTF-8 字节（BCrypt 边界）、同时包含大写/小写/数字/特殊字符、
 * 不含空白字符、不在弱口令列表、不包含当前用户名（用户名长度 >= 3 时判断）。</p>
 *
 * <p>同时提供一次性随机初始密码生成器，保证生成的密码满足上述全部规则。</p>
 */
public final class PasswordPolicy {

    private static final int MIN_LENGTH = 12;
    private static final int MAX_BYTES = 72;
    private static final int RANDOM_PASSWORD_LENGTH = 24;

    private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijkmnopqrstuvwxyz";
    private static final String DIGIT = "23456789";
    private static final String SPECIAL = "!@#$%^&*()-_=+[]{}?,.;:";
    private static final String ALL = UPPER + LOWER + DIGIT + SPECIAL;

    private static final Set<String> WEAK_PASSWORDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "123456", "12345678", "123456789", "1234567890", "password", "password123", "passwd",
            "admin", "admin123", "admin123456", "root", "toor", "qwerty", "qwerty123", "abc123",
            "abc123456", "111111", "000000", "666666", "888888", "a123456", "iloveyou", "letmein",
            "welcome", "monkey", "dragon", "sunshine", "princess", "football", "1q2w3e4r"
    )));

    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordPolicy() {
    }

    /**
     * 校验用户自行设置的密码强度，不符合规则时抛出 {@link BadRequestException}。
     *
     * @param rawPassword 明文密码
     * @param username    当前用户名（用于避免密码包含用户名）
     */
    public static void validate(String rawPassword, String username) {
        if (rawPassword == null || rawPassword.length() < MIN_LENGTH) {
            throw new BadRequestException("密码长度至少 " + MIN_LENGTH + " 位");
        }
        int byteLength = rawPassword.getBytes(StandardCharsets.UTF_8).length;
        if (byteLength > MAX_BYTES) {
            throw new BadRequestException("密码不能超过 " + MAX_BYTES + " 个 UTF-8 字节");
        }
        if (rawPassword.chars().anyMatch(Character::isWhitespace)) {
            throw new BadRequestException("密码不能包含空白字符");
        }
        boolean upper = false;
        boolean lower = false;
        boolean digit = false;
        boolean special = false;
        for (char c : rawPassword.toCharArray()) {
            if (Character.isUpperCase(c)) {
                upper = true;
            } else if (Character.isLowerCase(c)) {
                lower = true;
            } else if (Character.isDigit(c)) {
                digit = true;
            } else {
                special = true;
            }
        }
        if (!upper || !lower || !digit || !special) {
            throw new BadRequestException("密码必须同时包含大写字母、小写字母、数字和特殊字符");
        }
        if (WEAK_PASSWORDS.contains(rawPassword.toLowerCase(java.util.Locale.ROOT))) {
            throw new BadRequestException("密码属于弱口令，请更换");
        }
        if (username != null && username.trim().length() >= 3
                && rawPassword.toLowerCase(java.util.Locale.ROOT).contains(username.trim().toLowerCase(java.util.Locale.ROOT))) {
            throw new BadRequestException("密码不能包含当前用户名");
        }
    }

    /**
     * 生成满足强度策略的 24 位随机一次性初始密码。
     */
    public static String generateRandomPassword() {
        char[] password = new char[RANDOM_PASSWORD_LENGTH];
        password[0] = pick(UPPER);
        password[1] = pick(LOWER);
        password[2] = pick(DIGIT);
        password[3] = pick(SPECIAL);
        for (int i = 4; i < RANDOM_PASSWORD_LENGTH; i++) {
            password[i] = pick(ALL);
        }
        // 洗牌，避免固定的类别顺序
        for (int i = password.length - 1; i > 0; i--) {
            int j = RANDOM.nextInt(i + 1);
            char tmp = password[i];
            password[i] = password[j];
            password[j] = tmp;
        }
        return new String(password);
    }

    private static char pick(String source) {
        return source.charAt(RANDOM.nextInt(source.length()));
    }
}
