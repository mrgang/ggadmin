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
package vip.eladmin.common.config.properties;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import java.security.KeyFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * @author Zheng Jie
 * @website https://eladmin.vip
 * @description
 * @date 2020-05-18
 **/
@Slf4j
@Data
@Component
public class RsaProperties {

    public static String privateKey;

    @Value("${rsa.private_key:}")
    public void setPrivateKey(String privateKey) {
        if (!StringUtils.hasText(privateKey)) {
            throw new IllegalStateException("未配置 RSA_PRIVATE_KEY：必须通过环境变量注入 2048 位 PKCS8 私钥的 Base64，禁止使用内置密钥");
        }
        try {
            byte[] der = Base64.getDecoder().decode(privateKey.trim());
            KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("RSA_PRIVATE_KEY 不是有效的 PKCS8 Base64 RSA 私钥", e);
        }
        RsaProperties.privateKey = privateKey.trim();
        log.info("RSA 私钥校验通过");
    }
}
