package com.xiaokai.kimopic.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 缓存caffeine配置类
 */
@Configuration
public class CacheBeanConfig {

    @Bean
    public Cache<String, Object> localCache() {
        return Caffeine.newBuilder()
                .initialCapacity(1024)
                .maximumSize(10000L)
                // 设置缓存的过期时间
                .expireAfterWrite(Duration.ofMinutes(5))
                .build();
    }
}