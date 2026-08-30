# Kimo Pic 项目状态速览

> 本文件用于在新的对话中快速恢复项目上下文，请优先阅读；详细指南见 [docs/sa-token-guide.md](docs/sa-token-guide.md)。

## 项目概述

基于 **Spring Boot 3.5.3 + JDK 21** 的图片社区后端服务（端口 `8123`，统一前缀 `/api`）。核心能力：用户注册登录、个人/团队空间、图片上传（文件/URL）与处理（压缩 webp + 128×128 缩略图 + 主色调提取 + 自动清理原图）、图片审核、按颜色/以图搜图检索、多级缓存分页、空间统计分析、AI 扩图（阿里云百炼）、图片协同编辑（WebSocket + Disruptor + Redis 持久化回放）、Sa-Token 空间级细粒度权限。

数据库为 MySQL（`xm-kimopic`），Redis 存放会话与缓存（要求 6.0+，sa-token-redis-template 使用 `SET ... KEEPTTL`）。

## 技术栈

| 类别 | 选型 |
| --- | --- |
| 框架 | Spring Boot 3.5.3、Spring AOP、springdoc-openapi 2.8.9 + Knife4j 4.6.0 |
| ORM | MyBatis-Plus 3.5.17（含 jsqlparser 分页插件，`map-underscore-to-camel-case=false`，逻辑删除 `isDelete`） |
| 存储 | MySQL 8.0、Redis（Spring Data Redis + Spring Session + Caffeine 3.2.4 多级缓存） |
| 对象存储 | 腾讯云 COS（`cos_api` 5.6.227，数据万象压缩/缩略图） |
| AI | 阿里云百炼 DashScope（`aliYunAi.apiKey` 走环境变量 `ALIYUN_AI_API_KEY`） |
| 鉴权 | Sa-Token 1.46.0（spring-boot3-starter + redis-template，双账号体系） |
| 实时通信 | spring-boot-starter-websocket（图片协同编辑）、Disruptor 3.4.2（事件驱动） |
| 工具 | Hutool 5.8.46、jsoup 1.23.1（Bing 抓图）、Lombok |

构建：`./mvnw.cmd compile`（Windows）/ `mvn spring-boot:run`；打包产物 `target/`。

## Git 状态

- 分支 `master`；最近提交：`008be3a` 图片协同编辑事件 Redis 持久化与回放（websocket 模块首次入库）、`8cdb8e2` 图片与空间接口 Sa-Token 注解化权限校验、`051b823` 团队空间与成员管理。
- 工作区干净。

## Sa-Token 注解化改造备忘（已完成，提交 8cdb8e2）

核心是把原本散落在 Service 层的 `checkPictureAuth` 权限校验，统一上移到 Controller 层的 `@SaSpaceCheckPermission` 注解（AOP 由 Sa-Token 拦截器完成），并让图片/空间接口的 VO 返回 `permissionList` 供前端控制按钮显隐。具体：

1. **Controller 注解化**：`PictureController`（上传/URL上传/删除/查看/分页/两个缓存分页/以图搜图/颜色搜索/批量编辑/AI扩图）与 `SpaceUserController`（add/delete/get/list/edit 成员管理）全部加 `@SaSpaceCheckPermission`；`SpaceController.getSpaceVOById` 改用权限列表判空替代"仅本人或管理员"。
2. **VO 增加权限列表**：`PictureVO`、`SpaceVO` 新增 `permissionList` 字段，由 `SpaceUserAuthManager.getPermissionList(space, loginUser)` 计算。
3. **Service 层清理**：`PictureServiceImpl.checkPictureAuth` 标记 `@Deprecated`，upload/delete/edit/AI 扩图中的旧权限校验被注释（逻辑下沉注解层，代码中保留注释待后续删除）。
4. **登录同步 Sa-Token**：`UserServiceImpl` 登录时同时 `StpKit.SPACE.login(userId)` 并写会话，退出时 `StpKit.SPACE.logout()`。
5. **请求体可重读**：`HttpRequestWrapperFilter` + `RequestWrapper`（JSON 请求缓存），保证 SaInterceptor 读 body 后 Controller 仍能读。
6. **异常处理**：`GlobalExceptionHandler` 新增 `NotLoginException → 40100`、`NotPermissionException → 40101`。
7. **httpTest 重构**：新增 `_setup.http` 环境准备脚本（登录 5 账号、管理员建 3 测试账号、建团队空间、添加成员），`picture.http`/`space_user.http` 按角色场景整理。
8. **其他**：`CosManager`/`FileManager` 移入 `manager/file` 子包；`SpaceUserAuthContext` 移入 `manager/auth` 包；`application.yaml` 开启 `mybatis-plus.global-config.enable-sql-runner`；建表脚本移除 `space.uk_userId` 唯一约束（团队空间允许每用户建多个）；曾尝试 ShardingSphere 分片方案（`DynamicShardingManager`/`PictureShardingAlgorithm`）后**已回退**，pom 无相关依赖。

新增文档：`docs/sa-token-guide.md`（973 行 Sa-Token 鉴权体系完全指南，含 Mermaid 流程图）、`.planning/2026-08-28-sa-token-guide/` 计划记录。

## 鉴权体系（两套并存）

- **Spring Session**（`JSESSIONID`，Redis `spring:session:*`，超时 30 天与 Sa-Token 一致）：负责"是否登录/是否管理员"，`UserService.getLoginUser` + `@AuthCheck` AOP。
- **Sa-Token space 体系**（`satoken` Cookie/Header，Redis `satoken:space:*`，超时 30 天）：负责"在目标空间/图片上的权限码"，`StpKit.SPACE` + `@SaSpaceCheckPermission` 注解。
- **核心链路**：`SaInterceptor.preHandle` → `StpInterfaceImpl.getPermissionList(loginId, "space")` 根据请求中的 `id/spaceId/pictureId/spaceUserId` 反查资源归属 → 按登录用户在 `space_user` 的角色（viewer/editor/admin）从 `biz/spaceUserAuthConfig.json` 取权限码集合 → 命中 `NotPermissionException` 返回 40101。
- 关键配置类：`SaTokenConfigure`（注册 SaInterceptor、注解合并 `AnnotatedElementUtils.getMergedAnnotation`、`User` 加入 Sa-JSON 反序列化白名单）；`SaSpaceCheckPermission` 为组合注解（`@SaCheckPermission(type="space")` + `@AliasFor`）。
- 公共图库（`spaceId=null`）默认放行（权限上下文全空时返回管理员权限集）；私有空间仅创建人/管理员；团队空间按成员角色。

## 核心业务模块

| 模块 | 说明 |
| --- | --- |
| user | 注册/登录/退出/当前用户，管理员用户管理；注册自动建个人私有空间（锁池 + 事务防并发重复） |
| space | 私有(0)/团队(1)两种类型；非管理员每类仅一个；级别默认 0（普通版），非管理员限建普通版；管理员可批量补建老用户空间 |
| spaceUser | 空间成员管理（添加/移除/查询/编辑角色/我的团队空间列表 `listMyTeamSpace`）；创建人自动成为 admin 成员 |
| picture | 上传（文件/URL，携带 id 为重新上传）、编辑/删除（事务内扣减空间配额，锁池串行）、审核流、分页（实体/VO/三级缓存）、批量编辑（线程池异步）、Bing 批量抓取（优先原图地址）、按颜色/以图搜图 |
| outPainting | 阿里云 AI 扩图：创建任务（前置校验扩展量 > 0）、查询任务；发送字段 `x_scale` 与接收字段 `xScale` 注解分离 |
| websocket | 图片协同编辑（`/api/ws/picture/edit`）：Disruptor 事件驱动（Producer → RingBuffer → WorkHandler 单消费），仅团队空间 + `PICTURE_EDIT` 权限可握手；编辑操作按图片 ID 持久化 Redis List（`kimo:ws:picture:edit:action:{pictureId}`，RPUSH 追加 + 每次刷新 24h TTL），新用户加入按序回放历史操作并提示当前编辑者（`kimo:ws:picture:edit:editing:{pictureId}`，退出/断线 DEL）；内存态为主状态、Redis 为持久化副本，Redis 异常 try-catch 降级不影响广播；广播与持久化共用 Long→String 的 ObjectMapper 防精度丢失 |
| spaceAnalyze | 使用状态/分类/标签/大小分布/用户行为/排名六类分析；排名仅管理员，其余复用 `checkSpaceAuth` |
| file | 通用 COS 下载/上传（模板方法模式：`PictureUploadTemplate` + 文件/URL 两种实现） |

## 数据库表（sql/create_table.sql）

- `user`：账号/角色(user/admin/vip)/会员字段/分享码；`uk_userAccount` 唯一。
- `picture`：url/name/分类/标签/尺寸/审核字段(reviewStatus/reviewerId/reviewTime)/`thumbnailUrl`/`spaceId`(null=公共图库)/`picColor`；多个索引。
- `space`：name/级别(0/1/2)/配额(maxSize/maxCount/totalSize/totalCount)/`userId`/`spaceType`(0私有/1团队)；**无 userId 唯一约束**。
- `space_user`：`spaceId+userId` 唯一、`spaceRole`(viewer/editor/admin)。

## 环境要求与启动

- JDK 21、Maven 3.9+（或 `mvnw`）、MySQL 8.0、**Redis 6.0+**（必须，否则登录返回 50000）。
- 环境变量：`ALIYUN_AI_API_KEY`（AI 扩图）、`COS_SECRET_ID` / `COS_SECRET_KEY`（腾讯云 COS 密钥，均避免明文提交）。
- 启动：导入 `sql/create_table.sql` → 启动 Redis/MySQL → `mvn spring-boot:run` → 健康检查 `GET /api/health`、文档 `http://localhost:8123/api/doc.html`。
- 接口测试：IDEA HTTP Client，先跑 `httpTest/_setup.http` 再跑 `picture.http`/`space_user.http`；账号/密码见 `httpTest/http-client.env.json`（均为本地测试账号）。

## 已知问题与注意事项

1. ~~**管理员在私有空间权限缺陷**~~（已修复）：`StpInterfaceImpl` 的 `spaceUserId` 分支已兜底——登录用户非目标空间成员时按空间类型统一判权（私有空间创建人/全局管理员拥有全部权限）。
2. ~~**会话过期不一致**~~（已修复）：`spring.session.timeout` 已从 120 分钟调整为 2592000s（30 天），与 `sa-token.timeout` 一致，权限接口与登录态同时过期。
3. **安全设计留白**：请求上下文全字段为空默认放行（公共图库设计）；body 携带 `spaceUser` 对象时直接信任客户端角色，未校验。
4. **性能**：`StpInterfaceImpl` 每次鉴权都查库（无缓存），高并发需评估；`getRoleList` 为写死的模拟实现。
5. **已放弃分片**：ShardingSphere 分片方案已回退，`enable-sql-runner: true` 仍保留（后续大表方案需重新评估）。
6. **代码卫生**：`PictureServiceImpl` 中注释掉的旧权限校验代码待清理；`mybatis-plus` 关闭驼峰映射（`map-underscore-to-camel-case=false`），字段名须与数据库列名一致。
