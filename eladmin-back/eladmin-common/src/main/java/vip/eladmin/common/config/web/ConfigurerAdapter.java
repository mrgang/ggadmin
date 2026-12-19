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
package vip.eladmin.common.config.web;

import com.alibaba.fastjson2.JSONWriter;
import com.alibaba.fastjson2.support.config.FastJsonConfig;
import com.alibaba.fastjson2.support.spring.http.converter.FastJsonHttpMessageConverter;
import vip.eladmin.common.config.properties.FileProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.web.SortHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * WebMvcConfigurer
 *
 * @author Zheng Jie
 * @date 2018-11-30
 */
@Configuration
@EnableWebMvc
public class ConfigurerAdapter implements WebMvcConfigurer {

    /** 文件配置 */
    private final FileProperties properties;
    private final String sortParameter;
    private final ObjectProvider<SortHandlerMethodArgumentResolver> sortResolver;

    public ConfigurerAdapter(FileProperties properties,
                             @Value("${spring.data.web.sort.sort-parameter:sort}") String sortParameter,
                             ObjectProvider<SortHandlerMethodArgumentResolver> sortResolver) {
        this.properties = properties;
        this.sortParameter = sortParameter;
        this.sortResolver = sortResolver;
    }

    // 后端不处理跨域：生产由 nginx、本地开发由 Vite 反向代理，浏览器侧均为同源请求，
    // 无需 CorsFilter；如需跨域请在上游代理层配置 CORS 响应头。

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SortParameterInterceptor(sortParameter, sortResolver::getObject));
    }

    /**
     * 存储文件通过 /file/** 与 /avatar/** 静态映射匿名提供（SpringSecurityConfig 保持 permitAll，
     * 前端 <img> 依赖该行为）。对 .html/.htm/.svg 等可渲染后缀强制附件下载，避免存储型 XSS。
     * 使用响应包装器确保静态资源处理器设置的 Content-Type 不会覆盖强制的 octet-stream。
     * 若生产由 nginx 直接托管静态文件，需在 nginx 侧配置同样的响应头。
     */
    @Bean
    public Filter dangerousFileDownloadFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain filterChain) throws ServletException, IOException {
                String uri = request.getServletPath();
                if (uri == null || uri.isEmpty()) {
                    uri = request.getRequestURI();
                }
                if (uri == null) {
                    filterChain.doFilter(request, response);
                    return;
                }
                String lower = uri.toLowerCase(Locale.ROOT);
                boolean dangerous = (lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".svg"))
                        && (lower.startsWith("/file/") || lower.startsWith("/avatar/"));
                if (!dangerous) {
                    filterChain.doFilter(request, response);
                    return;
                }
                String name = uri.substring(uri.lastIndexOf('/') + 1);
                try {
                    name = URLDecoder.decode(name, "UTF-8");
                } catch (UnsupportedEncodingException e) {
                    // UTF-8 由 JVM 保证支持，解码失败时沿用原始名称
                }
                String encodedName;
                try {
                    encodedName = URLEncoder.encode(name, "UTF-8").replace("+", "%20");
                } catch (UnsupportedEncodingException e) {
                    encodedName = name.replaceAll("[^\\x20-\\x7E]", "_");
                }
                response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encodedName);
                filterChain.doFilter(request, new HttpServletResponseWrapper(response) {
                    @Override
                    public void setContentType(String type) {
                        // 忽略静态资源处理器的 MIME 推断，始终按二进制附件返回
                        super.setContentType("application/octet-stream");
                    }
                });
            }
        };
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        FileProperties.ElPath path = properties.getPath();
        String avatarUtl = toFileLocation(path.getAvatar());
        String pathUtl = toFileLocation(path.getPath());
        registry.addResourceHandler("/avatar/**").addResourceLocations(avatarUtl).setCachePeriod(0);
        registry.addResourceHandler("/file/**").addResourceLocations(pathUtl).setCachePeriod(0);
        registry.addResourceHandler("/**").addResourceLocations("classpath:/META-INF/resources/").setCachePeriod(0);
    }

    /**
     * 将相对或绝对目录转换为 Spring 可识别的绝对 file: 资源位置，并确保以 / 结尾。
     */
    private static String toFileLocation(String raw) {
        String normalized = raw == null ? "" : raw.replace("\\", "/");
        java.io.File dir = new java.io.File(normalized);
        if (!dir.isAbsolute()) {
            dir = dir.getAbsoluteFile();
        }
        String location = dir.getPath().replace("\\", "/");
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        return "file:" + location;
    }

    @Override
    public void configureMessageConverters(List<HttpMessageConverter<?>> converters) {
        // 配置 FastJsonHttpMessageConverter
        FastJsonHttpMessageConverter converter = new FastJsonHttpMessageConverter();
        List<MediaType> supportMediaTypeList = new ArrayList<>();
        supportMediaTypeList.add(MediaType.APPLICATION_JSON);
        FastJsonConfig config = new FastJsonConfig();
        config.setDateFormat("yyyy-MM-dd HH:mm:ss");
        // 开启引用检测
        config.setWriterFeatures(JSONWriter.Feature.ReferenceDetection);
        converter.setFastJsonConfig(config);
        converter.setSupportedMediaTypes(supportMediaTypeList);
        converter.setDefaultCharset(StandardCharsets.UTF_8);
        converters.add(converter);
    }
}
