package com.xiaokai.kimopic.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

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
                .expireAfter(new Expiry<String, Object>() {
                    @Override
                    public long expireAfterCreate(String key, Object value, long currentTime) {
                        // 随机过期时间：300~600 秒（5~10 分钟）
                        long randomSeconds = ThreadLocalRandom.current().nextLong(300, 600);
                        return TimeUnit.SECONDS.toNanos(randomSeconds);
                    }

                    @Override
                    public long expireAfterUpdate(String key, Object value,
                                                  long currentTime, long currentDuration) {
                        // 更新时保持不变，让缓存继续沿用原过期时间
                        return currentDuration;
                    }

                    @Override
                    public long expireAfterRead(String key, Object value,
                                                long currentTime, long currentDuration) {
                        // 读取时也不改变剩余时间
                        return currentDuration;
                    }
                })
                .recordStats() // 开启命中率统计
                .build();
    }
}