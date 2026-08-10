package com.xiaokai.kimopic;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

@SpringBootApplication
@MapperScan("com.xiaokai.kimopic.mapper")
@EnableAspectJAutoProxy(exposeProxy = true)
public class KimoPicApplication {

    public static void main(String[] args) {
        SpringApplication.run(KimoPicApplication.class, args);
    }

}
