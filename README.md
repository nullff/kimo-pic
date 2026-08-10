# Kimo Pic

基于 Spring Boot 3 的图片应用后端服务。

## 技术栈

- **JDK**: 21
- **框架**: Spring Boot 3.5.3
- **ORM**: MyBatis-Plus 3.5.17
- **数据库**: MySQL 8.0
- **接口文档**: Knife4j 4.6.0 + springdoc-openapi 2.8.9
- **工具库**: Hutool 5.8.46
- **其他**: Lombok、Spring AOP

## 快速开始

### 环境要求

- JDK 21+
- Maven 3.9+（或使用项目自带的 `mvnw`）
- MySQL 8.0

### 启动步骤

1. 创建数据库并导入初始化脚本（如有）。

2. 修改 `src/main/resources/application.yaml` 中的数据库连接配置：

   ```yaml
   spring:
     datasource:
       url: jdbc:mysql://localhost:3306/xm-kimoaiagent?serverTimezone=Asia/Shanghai&useUnicode=true&characterEncoding=utf-8&allowMultiQueries=true&useSSL=false
       username: root
       password: your_password
   ```

3. 启动应用：

   ```bash
   mvn spring-boot:run
   ```

4. 访问服务：

   - 健康检查：`GET http://localhost:8123/api/health`
   - 接口文档：`http://localhost:8123/api/doc.html`（Knife4j）

## 项目结构

```
kimo-pic
├── src/main/java/com/xiaokai/kimopic
│   ├── common       # 通用返回封装（BaseResponse、ResultUtils 等）
│   ├── config       # 配置类（CORS 等）
│   ├── controller   # 控制器（HealthController 等）
│   ├── exception    # 异常体系（BusinessException、全局异常处理器等）
│   ├── mapper       # MyBatis-Plus Mapper 接口
│   └── KimoPicApplication.java
├── src/main/resources
│   ├── application.yaml    # 应用配置
│   └── logback-spring.xml  # 日志配置
└── pom.xml
```

## 配置说明

| 配置项 | 说明 |
| --- | --- |
| `server.port` | 服务端口，默认 `8123` |
| `server.servlet.context-path` | 接口统一前缀，默认 `/api` |
| `mybatis-plus.configuration.map-underscore-to-camel-case` | 下划线转驼峰，当前为 `false` |
| `mybatis-plus.global-config.db-config.logic-delete-field` | 逻辑删除字段，当前为 `isDelete` |

## 构建打包

```bash
mvn package
```

构建产物为可执行 JAR，位于 `target/` 目录。
