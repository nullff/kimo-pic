package com.xiaokai.kimopic.manager.auth.annotation;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.json.SaJsonTemplateForJackson;
import cn.dev33.satoken.strategy.SaAnnotationStrategy;
import cn.dev33.satoken.strategy.SaJsonStrategy;
import com.xiaokai.kimopic.model.entity.User;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class SaTokenConfigure implements WebMvcConfigurer {

    // 注册 Sa-Token 拦截器，打开注解式鉴权功能
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 注册 Sa-Token 拦截器，打开注解式鉴权功能
        registry.addInterceptor(new SaInterceptor()).addPathPatterns("/**");
    }

    @PostConstruct
    public void rewriteSaStrategy() {
        // 重写Sa-Token的注解处理器，增加注解合并功能
        SaAnnotationStrategy.instance.getAnnotation = (element, annotationClass) -> {
            return AnnotatedElementUtils.getMergedAnnotation(element, annotationClass);
        };
    }

    @PostConstruct
    public void registerJsonAllowType() {
        // 将业务实体注册到 sa-token JSON 全局类型白名单，否则 Redis 会话反序列化会被拒绝
        SaJsonStrategy.instance.resetState();
        SaJsonStrategy.instance.registerAllowType(User.class);
        // 白名单在 JSON 模板构建时快照，若模板已构建需重建使其生效
        if (SaManager.getSaJsonTemplate() instanceof SaJsonTemplateForJackson) {
            SaManager.setSaJsonTemplate(new SaJsonTemplateForJackson());
        }
    }
}

