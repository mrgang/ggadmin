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
package vip.eladmin.system.service.impl;

import cn.hutool.core.lang.Dict;
import cn.hutool.extra.template.Template;
import cn.hutool.extra.template.TemplateConfig;
import cn.hutool.extra.template.TemplateEngine;
import cn.hutool.extra.template.TemplateUtil;
import lombok.RequiredArgsConstructor;
import vip.eladmin.common.constant.CacheKey;
import vip.eladmin.common.model.MailMessage;
import vip.eladmin.common.exception.BadRequestException;
import vip.eladmin.system.service.VerifyService;
import vip.eladmin.common.utils.RedisUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

/**
 * 邮箱验证码生成、缓存与校验服务实现
 *
 * @author Zheng Jie
 * @date 2018-12-26
 */
@Service
@RequiredArgsConstructor
public class VerifyServiceImpl implements VerifyService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final TemplateEngine TEMPLATE_ENGINE = TemplateUtil.createEngine(
            new TemplateConfig("template", TemplateConfig.ResourceMode.CLASSPATH));

    /** 连续输错几次后删除验证码并锁定目标 */
    private static final int MAX_FAIL_COUNT = 5;
    /** 输错超限后的锁定时长（分钟） */
    private static final int LOCK_MINUTES = 10;
    /** 同一目标两次发送验证码的最小间隔（秒） */
    private static final int SEND_COOLDOWN_SECONDS = 60;
    private static final String LOCKED_MESSAGE = "验证码错误次数过多，请重新获取";

    @Value("${code.expiration}")
    private Long expiration;
    private final RedisUtils redisUtils;

    @Override
    public MailMessage sendEmail(String email, String key) {
        String content;
        String redisKey = key + email;
        // 输错锁定期间不允许重新发送，否则锁定可被绕过
        if (redisUtils.hasKey(CacheKey.VERIFY_LOCK + redisKey)) {
            throw new BadRequestException(LOCKED_MESSAGE);
        }
        // 发送冷却：同一目标 60 秒内只能发送一次
        String cooldownKey = CacheKey.VERIFY_SEND_COOLDOWN + redisKey;
        if (redisUtils.hasKey(cooldownKey)) {
            throw new BadRequestException("验证码发送过于频繁，请稍后再试");
        }
        Template template = TEMPLATE_ENGINE.getTemplate("email.ftl");
        String oldCode = redisUtils.get(redisKey, String.class);
        if (oldCode == null) {
            String code = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
            // 存入缓存
            if (!redisUtils.set(redisKey, code, expiration)) {
                throw new BadRequestException("服务异常，请联系网站负责人");
            }
            content = template.render(Dict.create().set("code", code));
        } else {
            // 存在有效验证码时复用原验证码重新发送
            content = template.render(Dict.create().set("code", oldCode));
        }
        redisUtils.set(cooldownKey, "1", SEND_COOLDOWN_SECONDS);
        return new MailMessage(Collections.singletonList(email), "ELADMIN后台管理系统", content);
    }

    @Override
    public void validated(String key, String code) {
        // key 由业务前缀 + 邮箱/手机号组成，可直接作为按目标计数的身份
        String lockKey = CacheKey.VERIFY_LOCK + key;
        if (redisUtils.hasKey(lockKey)) {
            throw new BadRequestException(LOCKED_MESSAGE);
        }
        String value = redisUtils.get(key, String.class);
        if (value == null) {
            throw new BadRequestException("无效验证码");
        }
        if (code == null || !value.equals(code)) {
            String failKey = CacheKey.VERIFY_FAIL_COUNT + key;
            Long incremented = redisUtils.increment(failKey);
            long failCount = incremented == null ? 1L : incremented;
            redisUtils.expire(failKey, LOCK_MINUTES, TimeUnit.MINUTES);
            if (failCount >= MAX_FAIL_COUNT) {
                // 达到阈值：删除验证码、清理计数并锁定目标 10 分钟
                redisUtils.del(key, failKey);
                redisUtils.set(lockKey, "1", LOCK_MINUTES, TimeUnit.MINUTES);
                throw new BadRequestException(LOCKED_MESSAGE);
            }
            throw new BadRequestException("无效验证码");
        }
        // 验证成功：一次性消费验证码并清理失败计数
        redisUtils.del(key, CacheKey.VERIFY_FAIL_COUNT + key, lockKey);
    }
}
