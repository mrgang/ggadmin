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
package vip.eladmin.system.auth.token;

import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.core.util.IdUtil;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import vip.eladmin.common.exception.BadRequestException;
import vip.eladmin.system.auth.config.SecurityProperties;
import vip.eladmin.system.model.resp.JwtUserDto;
import vip.eladmin.common.utils.RedisUtils;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import javax.servlet.http.HttpServletRequest;
import java.security.Key;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * JWT 令牌签发、验签、会话键管理与自动续期核心组件
 *
 * @author /
 */
@Slf4j
@Component
public class TokenProvider implements InitializingBean {

    private Key signingKey;
    private JwtParser jwtParser;
    private final RedisUtils redisUtils;
    private final SecurityProperties properties;
    public static final String AUTHORITIES_UID_KEY = "userId";
    private static final Pattern SESSION_ID = Pattern.compile("[0-9a-f]{16}:[0-9a-f]{32}");

    public TokenProvider(SecurityProperties properties, RedisUtils redisUtils) {
        this.properties = properties;
        this.redisUtils = redisUtils;
    }

    @Override
    public void afterPropertiesSet() {
        String secret = properties.getBase64Secret();
        if (!StringUtils.hasText(secret)) {
            throw new IllegalStateException("请配置 JWT_BASE64_SECRET，须为至少 64 字节随机密钥的 Base64 编码");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(secret);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("JWT_BASE64_SECRET 必须是有效的 Base64 编码", e);
        }
        if (keyBytes.length < 64) {
            throw new IllegalStateException("JWT_BASE64_SECRET 解码后的长度必须至少为 64 字节（HS512 算法要求）");
        }
        Long validity = properties.getTokenValidityMs();
        if (validity == null || validity <= 0) {
            throw new IllegalStateException("请配置 jwt.token-validity-ms，且必须为正数（毫秒）");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        // 初始化 JwtParser
        jwtParser = Jwts.parserBuilder()
                .setSigningKey(signingKey) // 使用预生成的签名密钥
                .build();
    }

    /**
     * 创建带有绝对有效期（iat / exp）的 Token。
     * Token 到期后必须重新登录，不依赖 Redis 续期。
     *
     * @param user /
     * @return /
     */
    public String createToken(JwtUserDto user) {
        Map<String, Object> claims = new HashMap<>(6);
        claims.put(AUTHORITIES_UID_KEY, user.getUser().getId());
        long now = System.currentTimeMillis();
        long validity = properties.getTokenValidityMs();
        return Jwts.builder()
                .setClaims(claims)
                .setId(IdUtil.simpleUUID())
                .setSubject(user.getUsername())
                .setIssuedAt(new Date(now))
                .setExpiration(new Date(now + validity))
                .signWith(signingKey, SignatureAlgorithm.HS512)
                .compact();
    }

    /**
     * 依据Token 获取鉴权信息
     *
     * @param token /
     * @return /
     */
    public Authentication getAuthentication(String token) {
        Claims claims = getClaims(token);
        User principal = new User(claims.getSubject(), "******", new ArrayList<>());
        return new UsernamePasswordAuthenticationToken(principal, token, new ArrayList<>());
    }

    /**
     * 校验签名并解析 JWT Claims 载荷
     */
    public Claims getClaims(String token) {
        return jwtParser
                .parseClaimsJws(token)
                .getBody();
    }

    /**
     * 从 JWT Claims 载荷中解析签发时的用户 ID
     */
    public Long getUserId(Claims claims) {
        if (claims == null) {
            return null;
        }
        Object uidObj = claims.get(AUTHORITIES_UID_KEY);
        if (uidObj instanceof Number) {
            return ((Number) uidObj).longValue();
        }
        if (uidObj instanceof String && StringUtils.hasText((String) uidObj)) {
            try {
                return Long.valueOf(((String) uidObj).trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * 从 HTTP 请求头中提取去除前缀后的裸 JWT 字符串
     */
    public String getToken(HttpServletRequest request) {
        String requestHeader = request.getHeader(properties.getHeader());
        String prefix = properties.getTokenStartWith();
        return requestHeader != null && requestHeader.startsWith(prefix) ? requestHeader.substring(prefix.length()) : null;
    }

    /**
     * 根据合法 Token 计算其在 Redis 中对应的完整会话键
     */
    public String loginKey(String token) {
        if (!StringUtils.hasText(token)) {
            return null;
        }
        try {
            return sessionKeyPrefix() + getSessionId(token);
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * 从已验签 Token 中派生会话唯一标识（sha256(username) 前 16 位:jti）
     */
    public String getSessionId(String token) {
        Claims claims = getClaims(token);
        String username = claims.getSubject();
        if (!StringUtils.hasText(username)) {
            throw new IllegalArgumentException("会话缺少用户名");
        }
        String sessionId = userSessionSegment(username) + claims.getId();
        if (!SESSION_ID.matcher(sessionId).matches()) {
            throw new IllegalArgumentException("无效的会话标识");
        }
        return sessionId;
    }

    /**
     * 校验会话标识格式并拼装完整 Redis 会话键
     */
    public String sessionKey(String sessionId) {
        if (sessionId == null || !SESSION_ID.matcher(sessionId).matches()) {
            throw new BadRequestException("无效的会话标识");
        }
        return sessionKeyPrefix() + sessionId;
    }

    /**
     * 获取全局在线会话 Redis 键空间前缀
     */
    public String sessionKeyPrefix() {
        // 使用独立的键空间，升级前的会话只随原有效期过期。
        return "online_session:v2:" + properties.getOnlineKey();
    }

    /**
     * 获取指定用户专属的在线会话 Redis 键前缀
     */
    public String sessionKeyPrefix(String username) {
        return sessionKeyPrefix() + userSessionSegment(username);
    }

    private String userSessionSegment(String username) {
        return DigestUtil.sha256Hex(username).substring(0, 16) + ":";
    }
}
