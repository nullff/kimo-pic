package com.xiaokai.kimopic.redis;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@SpringBootTest
public class RedisStringTest {
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Test
    public void testRedisStringOperations(){
        // 获取操作对象
        ValueOperations<String, String> valueOperations = stringRedisTemplate.opsForValue();

        // key 和 value
        String key = "kimo-key";
        String value = "kimo-value";

        valueOperations.set(key, value);
        String str = valueOperations.get(key);
        Assertions.assertEquals(value, str, "新增操作失败");

        String updateValue = "kimo-update-value";
        valueOperations.set(key, updateValue);
        str = valueOperations.get(key);
        Assertions.assertEquals(updateValue, str, "更新操作失败");

        stringRedisTemplate.delete(key);
        String result = valueOperations.get(key);
        Assertions.assertNull(result, "删除操作失败");
    }
}

