# 调研发现（按主题记录）

## 依赖与版本

- sa-token-spring-boot3-starter 1.46.0 + sa-token-redis-template 1.46.0
- Spring Boot 3.5.3 / Java 21；另有 spring-session-data-redis
- sa-token-redis-template 自动装配 `SaTokenDaoForRedisTemplate`（基于 StringRedisTemplate，写入时使用 SET ... KEEPTTL，要求 Redis >= 6）

## 双会话设计

- Spring Session（JSESSIONID，Redis 存储）：负责"用户登录态"，供 `UserService.getLoginUser` 与 `@AuthCheck` AOP 使用
- Sa-Token 自定义 `StpLogic("space")`（`StpKit.SPACE`）：负责"空间级细粒度权限"，供 `@SaSpaceCheckPermission` 使用
- 登录时两者同时写入；登出时同时清理
- Sa-Token 全局 token-name 为 `satoken`（各 loginType 共用 cookie/header 名），Redis key 按 `satoken:space:token:` / `satoken:space:session:` 等前缀区分

## StpInterfaceImpl 权限集合流程（核心）

- `SaBeanInject.setStpInterface` 将 Spring 容器中的 `StpInterface` Bean 注册进 `SaManager`
- `SaInterceptor.preHandle` → `SaAnnotationStrategy.checkMethodAnnotation` → `SaCheckPermissionHandler._checkMethod` → `StpLogic(type="space").checkPermissionAnd/Or` → `StpLogic.getPermissionList(loginId)` → `SaManager.getStpInterface().getPermissionList(loginId, "space")` → `StpInterfaceImpl`
- `StpInterfaceImpl.getPermissionList` 决策顺序：
  1. loginType 非 space → 空集合
  2. 请求上下文全字段为空（公共图库/无目标 id）→ 返回 ADMIN_PERMISSIONS（默认放行）
  3. body 中携带 `spaceUser` 对象 → 直接按其角色返回权限（信任客户端，未校验）
  4. `spaceUserId` → 查目标成员 → 再查登录用户在同一空间的成员角色
  5. `spaceId` → 私有空间按 owner/admin；团队空间按 space_user 角色
  6. `pictureId` → 先查图片，公共图库按本人/admin/仅可看；空间图片回到空间逻辑
- `getAuthContextByRequest`：JSON 读 body（依赖 RequestWrapper），否则取 paramMap；`id` 字段按 URL 首段（picture/space/spaceUser）转成对应语义
- `getRoleList` 是写死的模拟实现（admin/super-admin），项目未实际使用 orRole

## 关键配置/注解

- `SaTokenConfigure`：注册 `SaInterceptor`（/**）；重写 `SaAnnotationStrategy.getAnnotation` 为 `AnnotatedElementUtils.getMergedAnnotation`（支持组合注解）；注册 `User.class` 到 `SaJsonStrategy` 白名单并重建 Jackson JSON 模板
- `@SaSpaceCheckPermission` 用 `@SaCheckPermission(type="space")` + `@AliasFor` 组合
- `@AuthCheck` + `AuthInterceptor`（AOP）是另一套基于 Spring Session 的用户角色校验，与 Sa-Token 空间权限并存

## 请求体可重读

- `HttpRequestWrapperFilter`（@Order(1)）只对 Content-Type=application/json 的请求包 `RequestWrapper`，缓存 body，保证 SaInterceptor 中读 body 后 Controller 还能读

## 权限配置

- `biz/spaceUserAuthConfig.json`：viewer=picture:view；editor=view+upload+edit+delete；admin=全部+spaceUser:manage
- `SpaceUserPermissionConstant` 定义权限码常量

## 异常处理

- `NotLoginException` → 40100；`NotPermissionException` → 40101（GlobalExceptionHandler）

## 潜在问题/注意事项（写进文档 FAQ）

- Sa-Token 30 天 vs Spring Session 120 分钟，过期时间不一致
- 请求上下文"全字段为空"返回 ADMIN_PERMISSIONS，属于"默认放行"设计，业务层需自行过滤（如公开图库只返回已过审图片）
- body 携带 spaceUser 对象时直接信任客户端
- `spaceUserId` 分支注释提到"管理员在私有空间没权限"的边界
- `getRoleList` 写死，扩展多角色时需要改
- StpInterfaceImpl 每次鉴权都查库（无缓存），高并发需评估
