# Kimo Pic

基于 Spring Boot 3 的图片社区后端服务，支持用户注册登录、用户空间（私有 / 团队协作）、图片上传（文件 / URL）、图片编辑与审核、按颜色 / 以图搜图检索、多条件分页查询、空间统计分析、AI 智能扩图，图片文件存储于腾讯云 COS 对象存储，上传时自动压缩、生成缩略图并提取主色调。

## 功能特性

- **用户模块**：注册、登录、退出、获取当前用户信息，管理员用户管理（增删改查、分页）
- **空间模块**：注册成功后自动创建个人空间，每个用户一个私有空间（用户级锁池 + 事务保证唯一；团队空间支持一用户多空间，故 space 表不设 userId 唯一约束），支持创建（未指定名称/级别/类型时使用默认值，非管理员仅可建普通版）、删除、编辑（本人）、更新（管理员）、单查与分页（实体 / VO 两套接口，普通用户仅能查看自己的空间），管理员可一键为未创建私人空间的历史用户批量创建（兼容老用户）
- **团队协作**：空间分私有（0）与团队（1）两种类型，非管理员每类空间仅可创建一个（管理员不限，故 space 表不再对 userId 建唯一约束）；团队空间创建者自动成为管理员成员，支持成员管理（添加 / 移除 / 查询 / 编辑角色、我的团队空间列表），成员角色分浏览者 viewer / 编辑者 editor / 管理员 admin
- **权限认证**：基于 Sa-Token 双账号体系（用户会话 + 空间会话）实现空间级细粒度权限控制，接口通过 `@SaSpaceCheckPermission` 注解声明所需权限码（成员管理、图片查看 / 上传 / 编辑 / 删除），权限由 `StpInterfaceImpl` 按请求上下文（spaceId / pictureId / spaceUserId）动态计算，角色与权限映射由 `biz/spaceUserAuthConfig.json` 配置驱动，Token 持久化到 Redis；图片 / 空间接口的 VO 附带当前用户 `permissionList` 权限列表供前端控制按钮显隐；JSON 请求体通过 `RequestWrapper` 缓存实现可重复读取
- **图片模块**：文件 / URL 上传（携带图片 id 时重新上传更新，支持指定空间 spaceId，上传目录按空间划分）、编辑、删除、分页查询（实体与 VO 两套接口，支持按空间 id 过滤、仅查公共空间）、标签与分类、批量编辑（分类 / 标签 / 重命名，线程池异步分批更新）、Bing 壁纸批量抓取（优先使用原图地址）
- **图片处理**：上传时通过腾讯云数据万象自动压缩为 webp 格式并生成 128×128 缩略图，压缩成功后自动删除原图节省存储空间；提取图片主色调 picColor 并落库，管理员可一键修复 picColor 为空的历史图片（复用上传流程重新上传并同步空间配额）
- **图片检索**：按主色调颜色搜索图片（颜色相似度计算）、以图搜图（基于 Bing 图片搜索，传入图片 URL 返回相似图片列表）
- **AI 扩图**：接入阿里云百炼（DashScope）图像外扩能力，支持按像素扩展（top/bottom/left/right offset）与按比例扩展（x/y scale），提供创建任务与查询任务接口；提交前校验扩图参数（至少一个方向扩展量 > 0），扩图请求发送字段（`x_scale`）与前端接收字段（`xScale`）通过注解分离
- **空间分析**：提供空间使用状态（用量 / 配额）、分类统计、标签统计、大小分布、用户上传行为、空间排名六类分析接口，排名分析仅管理员可用，其余接口按空间归属校验权限（复用 `checkSpaceAuth`）
- **审核机制**：图片待审核 / 通过 / 拒绝状态流转，管理员审核并记录审核人与审核时间
- **图片协同编辑**：基于 WebSocket（`/api/ws/picture/edit`）的图片实时协同编辑，仅团队空间且具备 `PICTURE_EDIT` 权限的成员可连接，Disruptor 无锁队列事件驱动解耦消息处理；编辑操作（放大 / 缩小 / 左旋 / 右旋）按图片 ID 持久化到 Redis 操作记录流（RPUSH 追加、每次写入刷新 24 小时 TTL），新用户加入时按序回放历史操作恢复最新编辑状态并提示当前编辑者；当前编辑者状态同步到 Redis（退出 / 断线自动清理），内存态为主状态、Redis 为持久化副本，Redis 异常自动降级不影响广播主流程；用户退出登录或会话失效后服务端以自定义关闭码 4001 主动断开其全部连接，禁止登出后继续编辑
- **缓存机制**：Caffeine 本地缓存 + Redis 多级缓存分页查询，两级缓存均采用 5~10 分钟随机过期时间防止雪崩；已废弃的单级缓存接口（Redis / Caffeine）保留兼容；提供管理员手动刷新接口（清除 Caffeine 与 Redis 中的分页列表缓存，下次访问时重新生成）
- **会话管理**：基于 Spring Session + Redis 的分布式会话，登录状态可跨实例共享，Session 超时 30 天（与 Sa-Token 保持一致，避免权限接口与登录态过期不一致）
- **对象存储**：基于腾讯云 COS，公共图库按用户 id、空间图片按空间 id 划分目录；采用模板方法模式统一处理文件上传与 URL 抓取；删除图片时异步清理 COS 关联对象（原图、压缩图、缩略图）
- **权限控制**：基于 `@AuthCheck` 注解 + AOP 拦截器区分普通用户与管理员；图片操作按空间隔离——公共图库图片仅本人或管理员可操作，私有空间图片仅空间创建人可操作，团队空间按成员角色（viewer / editor / admin），全局管理员对所有空间拥有全部权限（含成员管理）
- **接口文档**：Knife4j + springdoc-openapi 自动生成在线接口文档

## 技术栈

- **JDK**: 21
- **框架**: Spring Boot 3.5.3
- **ORM**: MyBatis-Plus 3.5.17（含 mybatis-plus-jsqlparser 分页插件）
- **数据库**: MySQL 8.0
- **对象存储**: 腾讯云 COS SDK 5.6.227
- **AI 服务**: 阿里云百炼 DashScope（图像外扩 image-out-painting）
- **权限认证**: Sa-Token 1.46.0（spring-boot3-starter + Redis 持久化，双账号体系）
- **缓存**: Redis（Spring Data Redis、Spring Session Data Redis）、Caffeine 3.2.4
- **HTML 解析**: jsoup 1.23.1（Bing 图片抓取）
- **接口文档**: Knife4j 4.6.0 + springdoc-openapi 2.8.9
- **实时通信**: spring-boot-starter-websocket（图片协同编辑）、Disruptor 3.4.2（事件驱动消息处理）
- **工具库**: Hutool 5.8.46
- **其他**: Lombok、Spring AOP

## 快速开始

### 环境要求

- JDK 21+
- Maven 3.9+（或使用项目自带的 `mvnw`）
- MySQL 8.0
- Redis 6+（登录会话与缓存功能依赖，未启动会影响登录和缓存接口）
- 腾讯云 COS 存储桶（用于图片存储，密钥通过环境变量 `COS_SECRET_ID` / `COS_SECRET_KEY` 注入）
- 阿里云百炼 API Key（AI 扩图功能依赖，通过环境变量 `ALIYUN_AI_API_KEY` 注入）

### 启动步骤

1. 创建数据库（如 `xm-kimopic`），并导入初始化脚本：

   ```bash
   mysql -uroot -p < sql/create_table.sql
   ```

   脚本会创建 `user`（用户）、`picture`（图片，含审核字段、缩略图地址 `thumbnailUrl`、空间关联 `spaceId` 与主色调 `picColor`）、`space`（空间，含 `spaceType` 空间类型；团队空间允许一用户多空间，故不设 `userId` 唯一约束）、`space_user`（空间成员，含 `spaceId + userId` 唯一约束与 `spaceRole` 角色）四张表及对应索引。

2. 修改 `src/main/resources/application.yaml` 中的数据库连接配置：

   ```yaml
   spring:
     datasource:
       url: jdbc:mysql://localhost:3306/xm-kimopic?serverTimezone=Asia/Shanghai&useUnicode=true&characterEncoding=utf-8&allowMultiQueries=true&useSSL=false
       username: root
       password: your_password
   ```

3. 修改腾讯云 COS 配置（密钥通过环境变量 `COS_SECRET_ID` / `COS_SECRET_KEY` 注入，避免明文提交）：

   ```yaml
   cos:
     client:
       host: https://<bucket>.cos.<region>.myqcloud.com
       secret-id: ${COS_SECRET_ID}
       secret-key: ${COS_SECRET_KEY}
       region: ap-nanjing
       bucket: your_bucket_name
   ```

4. 确认 Redis 服务已启动（默认 `localhost:6379`，登录会话与缓存均依赖，如无特殊需求无需修改配置）：

   ```yaml
   spring:
     data:
       redis:
         host: localhost
         port: 6379
   ```

5. 启动应用：

   ```bash
   mvn spring-boot:run
   ```

6. 访问服务：

   - 健康检查：`GET http://localhost:8123/api/health`
   - 接口文档：`http://localhost:8123/api/doc.html`（Knife4j，中文）

## 项目结构

```
kimo-pic
├── sql/create_table.sql                # 建表脚本（user、picture、space）
├── src/main/java/com/xiaokai/kimopic
│   ├── annotation                      # 鉴权注解（AuthCheck）
│   ├── aop                             # 鉴权拦截器（AuthInterceptor）
│   ├── api                             # 第三方能力接入（aliyunai：阿里云百炼 AI 扩图）
│   ├── common                          # 通用返回封装（BaseResponse、ResultUtils、分页请求等）
│   ├── config                          # 配置类（CORS、COS、JSON、MyBatis-Plus 分页插件、Session、缓存）
│   ├── constant                        # 常量（用户角色等）
│   ├── controller                      # 控制器（User / Picture / Space / SpaceAnalyze / SpaceUser / File / Health）
│   ├── exception                       # 异常体系（BusinessException、ErrorCode、全局异常处理器）
│   ├── manager                         # 能力管理（file 文件存储 / auth 空间权限 / upload 上传模板 / imagesearch 以图搜图 / websocket 协同编辑）
│   ├── mapper                          # MyBatis-Plus Mapper 接口
│   ├── model                           # 实体、DTO、枚举、VO
│   │   ├── dto                         # 请求参数（user / picture / space / analyze / spaceuser / file）
│   │   ├── entity                      # 数据库实体（User、Picture、Space、SpaceUser）
│   │   ├── enums                       # 枚举（审核状态、用户角色、空间级别、空间类型、空间角色）
│   │   └── vo                          # 视图对象（含用户信息、空间信息、分析结果、空间成员）
│   ├── service                         # 业务逻辑层（含实现）
│   └── KimoPicApplication.java
└── src/main/resources
    ├── mapper                          # MyBatis XML 映射文件
    ├── biz                             # 业务配置（spaceUserAuthConfig.json 空间角色权限）
    ├── application.yaml                # 应用配置
    └── logback-spring.xml              # 日志配置

另有：

- `docs/sa-token-guide.md`              # Sa-Token 鉴权体系完全指南（权限链路、权限矩阵、FAQ，附 Mermaid 流程图）
- `httpTest/`                           # IDEA HTTP Client 接口测试（_setup.http 环境准备 + picture / space_user / ws 场景）
- `PROJECT_STATE.md`                    # 项目状态速览（供新会话快速恢复上下文）
- `LICENSE`                             # MIT 开源协议
```

## 配置说明

| 配置项 | 说明 |
| --- | --- |
| `server.port` | 服务端口，默认 `8123` |
| `server.servlet.context-path` | 接口统一前缀，默认 `/api` |
| `spring.servlet.multipart.max-file-size` | 上传文件大小上限，默认 `10MB` |
| `spring.data.redis.host` / `port` | Redis 地址与端口，默认 `localhost:6379` |
| `spring.data.redis.database` | Redis 库编号，默认 `0` |
| `spring.data.redis.connect-timeout` | Redis 连接超时（毫秒），默认 `5000` |
| `spring.session.timeout` | Session 超时时间，默认 `2592000s`（30 天，与 sa-token.timeout 保持一致） |
| `spring.session.redis.namespace` | Session 在 Redis 中的 key 命名空间，默认 `spring:session` |
| `cos.client.host` | COS 访问域名 |
| `cos.client.secret-id` / `cos.client.secret-key` | COS 密钥，通过环境变量 `COS_SECRET_ID` / `COS_SECRET_KEY` 注入（勿明文提交） |
| `cos.client.region` | COS 地域 |
| `cos.client.bucket` | COS 存储桶 |
| `aliYunAi.apiKey` | 阿里云百炼 API Key（AI 扩图依赖，通过环境变量 `ALIYUN_AI_API_KEY` 注入，勿明文提交） |
| `sa-token.token-name` | Token 名称（同时也是 cookie 名称），默认 `satoken` |
| `sa-token.timeout` | Token 有效期（秒），默认 `2592000`（30 天），`-1` 永久有效 |
| `sa-token.active-timeout` | Token 最低活跃频率（秒），默认 `-1` 不限制 |
| `sa-token.is-concurrent` | 是否允许同一账号多地同时登录，默认 `true` |
| `sa-token.is-share` | 多端登录是否共用一个 token，默认 `false` |
| `sa-token.token-style` | Token 风格，默认 `uuid` |
| `mybatis-plus.configuration.map-underscore-to-camel-case` | 下划线转驼峰，当前为 `false` |
| `mybatis-plus.global-config.db-config.logic-delete-field` | 逻辑删除字段，当前为 `isDelete` |

## 构建打包

```bash
mvn package
```

构建产物为可执行 JAR，位于 `target/` 目录。

## License

本项目基于 [MIT License](LICENSE) 开源。
