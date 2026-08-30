# Kimo-Pic 项目 Sa-Token 鉴权体系完全指南

> 本文档基于当前仓库代码（Spring Boot 3.5.3 + Sa-Token 1.46.0）撰写，重点讲解：
> `StpInterfaceImpl` 如何为 `@SaSpaceCheckPermission` 注解动态计算“当前用户在某个空间/某张图片上的权限集合”，
> 以及 Sa-Token 与项目里另一套 `@AuthCheck`（Spring Session + AOP）鉴权之间的分工。

---

## 0. 速查：一页看懂本项目鉴权

```mermaid
flowchart LR
    A[客户端请求] --> B[HttpRequestWrapperFilter<br/>JSON 请求体缓存]
    B --> C[Sa-Token 上下文过滤器]
    C --> D[SaInterceptor<br/>扫描注解]
    D --> E{方法上有<br/>@SaSpaceCheckPermission?}
    E -- 否 --> F[进入 Controller]
    E -- 是 --> G[StpLogic space<br/>checkPermission]
    G --> H[StpInterfaceImpl.getPermissionList]
    H --> I{权限集合包含<br/>所需权限码?}
    I -- 是 --> F
    I -- 否 --> J[NotPermissionException<br/>→ 40101]
    F --> K[Controller 内还会用<br/>Spring Session 取登录用户]
```

一句话总结：

- **登录**时同时建立两套会话：Spring Session（`JSESSIONID`，用户登录态）和 Sa-Token `space` 会话（`satoken`，空间权限）。
- **鉴权**时 `@SaSpaceCheckPermission` 会走到 `StpInterfaceImpl.getPermissionList(loginId, "space")`，它根据**当前 HTTP 请求里的 id / spaceId / pictureId / spaceUserId** 反查出“这次请求要操作哪个空间/哪张图”，再结合登录用户在 `space_user` 表中的角色，从 `spaceUserAuthConfig.json` 里取出该角色拥有的权限码集合。
- Sa-Token 只负责“有没有这个权限码”，业务层再决定接口行为；`@AuthCheck` 则负责“是不是管理员”，两者互不替代。

---

## 1. Sa-Token 在本项目中的作用

### 1.1 为什么需要 Sa-Token

本项目的数据模型有三类资源访问场景：

| 资源 | 规则 |
| --- | --- |
| 公共图库（`picture.spaceId = null`） | 本人或管理员可操作，其他人仅可查看 |
| 私有空间（`space.spaceType = 0`） | 仅空间创建人（或全局管理员）可操作 |
| 团队空间（`space.spaceType = 1`） | 按 `space_user.spaceRole`（viewer / editor / admin）分配操作权限 |

如果只靠 `@AuthCheck`（“是不是管理员”）无法表达“同一个用户在 A 团队空间是编辑者、在 B 团队空间是浏览者”这种**上下文相关**的权限。
所以项目引入 Sa-Token 的 `StpInterface` 扩展点，把权限判断“推迟”到每次请求时，根据请求携带的资源 id 动态计算。

### 1.2 两套鉴权/登录态对比

| 维度 | Spring Session（项目自带） | Sa-Token `space` 体系 |
| --- | --- | --- |
| 会话载体 | `JSESSIONID` Cookie | `satoken` Cookie / Header |
| 存储 | Redis（`spring:session:*`） | Redis（`satoken:space:*`） |
| 登录动作 | `request.getSession().setAttribute("user_login", user)` | `StpKit.SPACE.login(userId)` |
| 取用户 | `UserService.getLoginUser(request)` | `StpKit.SPACE.getSessionByLoginId(id).get("user_login")` |
| 鉴权注解 | `@AuthCheck(mustRole=...)` + AOP | `@SaSpaceCheckPermission(...)` + SaInterceptor |
| 解决的问题 | “是否登录 / 是否全局管理员” | “在目标空间/图片上是否有某个权限码” |

### 1.3 依赖与版本

`pom.xml` 中的相关依赖：

```xml
<!-- Sa-Token 权限认证 -->
<dependency>
    <groupId>cn.dev33</groupId>
    <artifactId>sa-token-spring-boot3-starter</artifactId>
    <version>1.46.0</version>
</dependency>
<!-- Sa-Token 整合 RedisTemplate -->
<dependency>
    <groupId>cn.dev33</groupId>
    <artifactId>sa-token-redis-template</artifactId>
    <version>1.46.0</version>
</dependency>
```

`sa-token-redis-template` 会自动装配 `SaTokenDaoForRedisTemplate`（基于 Spring Data Redis 的 `StringRedisTemplate`），
所以 Sa-Token 的 token / session 默认就持久化到 Redis，而不是内存。

### 1.4 相关代码文件地图

| 文件 | 作用 |
| --- | --- |
| `src/main/java/.../manager/auth/StpKit.java` | 定义 `space` 账号体系（`StpLogic`） |
| `src/main/java/.../manager/auth/StpInterfaceImpl.java` | **核心**：权限/角色集合加载实现 |
| `src/main/java/.../manager/auth/SpaceUserAuthManager.java` | 角色 → 权限码映射、VO 权限列表计算 |
| `src/main/java/.../manager/auth/SpaceUserAuthContext.java` | 从请求中解析出的“授权上下文” |
| `src/main/java/.../manager/auth/annotation/SaTokenConfigure.java` | 注册 SaInterceptor、注解合并、JSON 白名单 |
| `src/main/java/.../manager/auth/annotation/SaSpaceCheckPermission.java` | 空间权限注解（组合 `@SaCheckPermission(type="space")`） |
| `src/main/java/.../manager/auth/model/SpaceUserAuthConfig.java` 等 | 权限配置模型 |
| `src/main/resources/biz/spaceUserAuthConfig.json` | **权限配置数据**（角色 → 权限码） |
| `src/main/java/.../aop/AuthInterceptor.java` + `annotation/AuthCheck.java` | 另一套“管理员”校验 |
| `src/main/java/.../config/RequestWrapper.java` + `HttpRequestWrapperFilter.java` | 让 JSON 请求体可被重复读取 |
| `src/main/java/.../exception/GlobalExceptionHandler.java` | Sa-Token 异常 → 统一错误码 |

---

## 2. 核心概念速览

### 2.1 StpLogic 与 loginType（多账号体系）

Sa-Token 支持多套“账号体系”，每套是一个 `StpLogic`，用 `loginType` 区分：

- `StpUtil.stpLogic`：默认体系，`loginType = "login"`，本项目**没使用**。
- `StpKit.SPACE = new StpLogic("space")`：空间体系，**本项目真正使用的**。

```java
@Component
public class StpKit {
    public static final String SPACE_TYPE = "space";
    public static final StpLogic DEFAULT = StpUtil.stpLogic;      // 未使用
    public static final StpLogic SPACE = new StpLogic(SPACE_TYPE); // 空间账号体系
}
```

`@Component` 的目的是让这个类在 Spring 启动时被实例化，从而保证静态属性 `SPACE` 被初始化并注册到 `SaManager`。
同一个 token 名（`satoken`）在不同 loginType 下通过 Redis key 前缀区分：
`satoken:space:token:*`、`satoken:space:session:*` 等。

### 2.2 SaManager 与 StpInterface

`SaManager` 是 Sa-Token 的全局单例注册表，保存当前使用的 `SaTokenDao`、`StpInterface`、`SaJsonTemplate` 等。

- `StpInterface` 是 Sa-Token 定义的扩展接口：

```java
public interface StpInterface {
    List<String> getPermissionList(Object loginId, String loginType);
    List<String> getRoleList(Object loginId, String loginType);
}
```

- Spring Boot 整合时，`SaBeanInject.setStpInterface(...)` 会自动把容器中的 `StpInterface` Bean 注入 `SaManager`。
- 因此，项目里的 `StpInterfaceImpl`（`@Component`）就是全局唯一的权限/角色加载器。

### 2.3 角色 vs 权限码

本项目有两套“角色”概念，不要混淆：

| 概念 | 存储 | 用途 |
| --- | --- | --- |
| 用户角色 `userRole` | `user` 表：`user / admin / vip` | `@AuthCheck`、`UserService.isAdmin` |
| 空间角色 `spaceRole` | `space_user` 表：`viewer / editor / admin` | `StpInterfaceImpl` 权限计算 |
| 权限码 `permission` | `spaceUserAuthConfig.json`：`picture:view` 等 | `@SaSpaceCheckPermission(value=...)` |

---

## 3. 配置层精讲

### 3.1 application.yaml

```yaml
sa-token:
  token-name: satoken        # token/cookie 名称
  timeout: 2592000           # 30 天
  active-timeout: -1         # 不冻结
  is-concurrent: true        # 允许同账号多地登录
  is-share: false            # 每次登录生成新 token
  token-style: uuid
  is-log: true
```

### 3.2 SaTokenConfigure：三件事

```java
@Configuration
public class SaTokenConfigure implements WebMvcConfigurer {

    // 1. 注册 Sa-Token 拦截器，打开注解式鉴权
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor()).addPathPatterns("/**");
    }

    // 2. 重写注解处理器，支持“组合注解 + @AliasFor”
    @PostConstruct
    public void rewriteSaStrategy() {
        SaAnnotationStrategy.instance.getAnnotation = (element, annotationClass) ->
                AnnotatedElementUtils.getMergedAnnotation(element, annotationClass);
    }

    // 3. 把 User 实体加入 Sa-Token JSON 反序列化白名单
    @PostConstruct
    public void registerJsonAllowType() {
        SaJsonStrategy.instance.resetState();
        SaJsonStrategy.instance.registerAllowType(User.class);
        if (SaManager.getSaJsonTemplate() instanceof SaJsonTemplateForJackson) {
            SaManager.setSaJsonTemplate(new SaJsonTemplateForJackson());
        }
    }
}
```

逐条解释：

1. **`SaInterceptor`**：Spring MVC 拦截器，`preHandle` 时对 HandlerMethod 执行注解扫描（`SaAnnotationStrategy.checkMethodAnnotation`）。不注册它，`@SaSpaceCheckPermission` 不会生效。
2. **注解合并**：Sa-Token 默认用 `AnnotatedElement.getAnnotation(clazz)` 找注解，它不会向“注解的注解”递归查找。项目自定义了 `@SaSpaceCheckPermission`，它上面又标了 `@SaCheckPermission(type="space")` 并通过 `@AliasFor` 透传参数，所以必须用 Spring 的 `AnnotatedElementUtils.getMergedAnnotation` 才能解析出“方法上的 `SaSpaceCheckPermission` 等价于一个 `SaCheckPermission`”。
3. **JSON 白名单**：`User` 对象被存进了 Sa-Token 的 session（Redis JSON），取出时要反序列化。Sa-Token 的 Jackson 模板有“允许反序列化类型白名单”防攻击机制，这里把 `User` 加进去；重建模板是为了让白名单快照生效。

### 3.3 @SaSpaceCheckPermission 组合注解

```java
@SaCheckPermission(type = StpKit.SPACE_TYPE)   // 关键：指定走 space 账号体系
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface SaSpaceCheckPermission {

    @AliasFor(annotation = SaCheckPermission.class)
    String[] value() default {};

    @AliasFor(annotation = SaCheckPermission.class)
    SaMode mode() default SaMode.AND;

    @AliasFor(annotation = SaCheckPermission.class)
    String[] orRole() default {};
}
```

用法示例：

```java
@SaSpaceCheckPermission(value = SpaceUserPermissionConstant.PICTURE_UPLOAD)
public BaseResponse<PictureVO> uploadPicture(...)
```

效果等价于 `@SaCheckPermission(value="picture:upload", type="space")`。

---

## 4. 登录 / 登出：两套会话如何建立

### 4.1 登录流程

```mermaid
sequenceDiagram
    participant C as 客户端
    participant UC as UserController
    participant US as UserServiceImpl
    participant SS as Spring Session(Redis)
    participant SK as StpKit.SPACE
    participant R as Sa-Token Redis Dao

    C->>UC: POST /api/user/login
    UC->>US: userLogin(account, password, request)
    US->>US: MD5(kimo+password) 校验
    US->>US: 查 user 表
    US->>SS: session.setAttribute("user_login", user)
    Note over SS: Redis 中写入 spring:session 会话
    US->>SK: login(user.getId())
    SK->>R: 写 satoken:space:token:* / session:* / token-session:*
    US->>SK: getSession().set("user_login", user)
    Note over SK: Redis 中 satoken:space:session 保存 User JSON
    US-->>UC: LoginUserVO
    UC-->>C: Set-Cookie: satoken=xxx; JSESSIONID=yyy
```

### 4.2 代码逐行精讲

```java
// UserServiceImpl.userLogin 关键片段
// 3. 记录用户的登录态（Spring Session，供 @AuthCheck / getLoginUser 使用）
request.getSession().setAttribute(USER_LOGIN_STATE, user);

// 4. 记录用户登录态到 Sa-Token，便于空间鉴权时使用
StpKit.SPACE.login(user.getId());
StpKit.SPACE.getSession().set(USER_LOGIN_STATE, user);
```

`StpKit.SPACE.login(userId)` 内部做了这些事：

1. 生成 token（`uuid` 风格）。
2. 通过 `SaTokenDaoForRedisTemplate` 写入：
   - `satoken:space:token:<token>` → `userId`
   - `satoken:space:token-session:<token>` → 该 token 对应的 session 引用
   - `satoken:space:last-active:<token>` → 最近活跃时间（本项目 `active-timeout=-1`，不冻结）
   - `satoken:space:session:<userId>` → session 数据
3. 通过响应头/`Set-Cookie` 把 `satoken=<token>` 返回给前端。

`StpKit.SPACE.getSession().set("user_login", user)` 把完整的 `User` 对象放进 Sa-Token session。
之后 `StpInterfaceImpl` 中 `getSessionByLoginId(loginId).get(USER_LOGIN_STATE)` 取出的就是这个对象。

### 4.3 登录后 Redis 里有什么

```text
satoken:space:token:<uuid>            → "2086891718628151297"
satoken:space:token-session:<uuid>    → session id
satoken:space:last-active:<uuid>      → 时间戳
satoken:space:session:<userId>        → {"user_login":{User JSON}, ...}

spring:session:sessions:<sessionId>   → Spring Session 数据
spring:session:index:*                → Spring Session 索引
```

### 4.4 登出

```java
request.getSession().removeAttribute(USER_LOGIN_STATE);  // 清 Spring Session
StpKit.SPACE.logout();                                    // 清 Sa-Token space 会话
```

---

## 5. 注解鉴权全链路（从请求到 StpInterfaceImpl）

### 5.1 时序图

```mermaid
sequenceDiagram
    participant C as 客户端
    participant F as Filter(JSON包装/上下文)
    participant DI as DispatcherServlet
    participant SI as SaInterceptor
    participant AS as SaAnnotationStrategy
    participant H as SaCheckPermissionHandler
    participant SL as StpLogic("space")
    participant SM as SaManager
    participant SPI as StpInterfaceImpl
    participant B as 业务Service/DB

    C->>F: GET/POST /api/picture/get/vo?id=xxx<br/>Cookie: satoken=...; JSESSIONID=...
    F->>DI: 请求（JSON body 已被缓存到 RequestWrapper）
    DI->>SI: handler.preHandle
    SI->>AS: checkMethodAnnotation(method)
    AS->>H: 发现 @SaCheckPermission(type="space", value="picture:view")
    H->>SL: checkPermission("picture:view")
    SL->>SL: getLoginId()（读 satoken → Redis 解析 userId，未登录抛 NotLoginException）
    SL->>SM: getStpInterface().getPermissionList(userId, "space")
    SM->>SPI: getPermissionList(userId, "space")
    SPI->>SPI: 从请求构建 SpaceUserAuthContext
    SPI->>B: 查 picture / space / space_user
    SPI->>SPI: 根据角色从配置取权限码集合
    SPI-->>SL: ["picture:view", ...]
    SL-->>H: 包含 picture:view → 放行
    H-->>SI: 校验通过
    SI-->>DI: true，进入 Controller
```

### 5.2 内部细节

1. `SaInterceptor.preHandle` 只处理 `HandlerMethod`，调用 `SaAnnotationStrategy.instance.checkMethodAnnotation.accept(method)`。
2. `SaAnnotationStrategy` 内部有一张“注解类型 → 处理器”表，默认注册了 `SaCheckLogin`、`SaCheckRole`、`SaCheckPermission` 等处理器。
3. 因为配置里重写了 `getAnnotation` 为 `AnnotatedElementUtils.getMergedAnnotation`，所以方法上的 `@SaSpaceCheckPermission` 能被识别成 `@SaCheckPermission`。
4. `SaCheckPermissionHandler._checkMethod(type, value, mode, orRole)` 先 `SaManager.getStpLogic(type, false)` 拿到 `loginType="space"` 的 `StpLogic`，再调用：
   - `mode = AND` → `checkPermissionAnd(value...)`
   - `mode = OR` → `checkPermissionOr(value...)`
   - 如果抛了 `NotPermissionException`，再看 `orRole` 里有没有角色能通过，任一通过也算通过。
5. `checkPermissionAnd` 的第一步是 `getLoginId()`：未登录直接抛 `NotLoginException`（所以 `@SaSpaceCheckPermission` 天然隐含“必须已登录”）。
6. 然后是 `getPermissionList(loginId)` → `SaManager.getStpInterface().getPermissionList(loginId, "space")` → 进入 `StpInterfaceImpl`。
7. 最后比对权限码：`List.contains(requiredCode)`，不满足抛 `NotPermissionException`。

---

## 6. StpInterfaceImpl 深度精讲（重点章节）

### 6.1 类概览

```java
@Component
public class StpInterfaceImpl implements StpInterface {
    @Value("${server.servlet.context-path}") private String contextPath; // "/api"
    @Resource private SpaceUserAuthManager spaceUserAuthManager;
    @Resource private SpaceUserService spaceUserService;
    @Resource private PictureService pictureService;
    @Resource private UserService userService;
    @Resource private SpaceService spaceService;

    @Override public List<String> getPermissionList(Object loginId, String loginType) { ... }
    @Override public List<String> getRoleList(Object loginId, String loginType) { ... }
}
```

### 6.2 getPermissionList 完整精讲

#### 第一步：只服务 `space` 体系

```java
if (!StpKit.SPACE_TYPE.equals(loginType)) {
    return new ArrayList<>();
}
```

`StpInterfaceImpl` 是全局唯一的实现，默认体系（`login`）如果也用它，会拿到空权限集合。这保证了项目里只有 `@SaSpaceCheckPermission`（type=space）有意义，普通的 `@SaCheckPermission` 一律校验不通过。

#### 第二步：准备“管理员权限集合”和“请求上下文”

```java
List<String> ADMIN_PERMISSIONS = spaceUserAuthManager.getPermissionsByRole(SpaceRoleEnum.ADMIN.getValue());
SpaceUserAuthContext authContext = getAuthContextByRequest();
```

- `ADMIN_PERMISSIONS` = 配置里 `admin` 角色的全部 5 个权限码。
- `authContext` 是从当前 HTTP 请求解析出的“这次要操作谁”。

#### 第三步：上下文全空 = 公共图库/无资源目标 → 默认放行

```java
if (isAllFieldsNull(authContext)) {
    return ADMIN_PERMISSIONS;
}
```

这是本项目最重要的一个“约定”：

- 如果请求里**没有任何** `id / pictureId / spaceId / spaceUserId` 等字段，说明要么是操作公共图库（不带 spaceId 的上传、公开列表查询），要么是纯登录接口。
- 此时返回管理员权限集合，即**所有权限都放行**；具体能看到哪些数据由 Controller/Service 再过滤（例如普通用户只能查到已过审的公开图片）。

> ⚠️ 这也意味着：只要携带合法 `satoken`，任何用户都能通过这里的注解校验。因此**凡是不带资源 id 的接口，业务层必须自己做数据范围过滤**。

#### 第四步：从 Sa-Token session 取登录用户

```java
User loginUser = (User) StpKit.SPACE.getSessionByLoginId(loginId).get(USER_LOGIN_STATE);
ThrowUtils.throwIf(loginUser == null, ErrorCode.NOT_LOGIN_ERROR, "未登录");
Long userId = loginUser.getId();
```

- `loginId` 就是登录时写入的 `user.getId()`。
- `getSessionByLoginId(loginId)` 会从 Redis 加载 `satoken:space:session:<userId>`。
- `USER_LOGIN_STATE = "user_login"`，与 Spring Session 的 key 相同，登录时两边都存了 User。

#### 第五步：请求体直接携带 spaceUser 对象 → 直接信任

```java
SpaceUser spaceUser = authContext.getSpaceUser();
if (spaceUser != null) {
    return spaceUserAuthManager.getPermissionsByRole(spaceUser.getSpaceRole());
}
```

`SpaceUserAuthContext` 里有一个 `spaceUser` 字段，如果客户端在 JSON body 里塞了一个 `spaceUser` 对象，代码**不查库、不校验归属**，直接按它给的 `spaceRole` 返回权限。
当前项目没有接口依赖这个特性，它更像为未来“前端直接传成员对象”预留的入口。**从安全角度看这是一个信任客户端的点**，新增接口时不要轻易使用。

#### 第六步：有 spaceUserId → 按“目标成员所在空间”判断

```java
Long spaceUserId = authContext.getSpaceUserId();
if (spaceUserId != null) {
    spaceUser = spaceUserService.getById(spaceUserId);
    ThrowUtils.throwIf(spaceUser == null, ErrorCode.NOT_FOUND_ERROR, "空间用户不存在");

    SpaceUser loginSpaceUser = spaceUserService.lambdaQuery()
            .eq(SpaceUser::getSpaceId, spaceUser.getSpaceId())
            .eq(SpaceUser::getUserId, userId)
            .one();
    if (loginSpaceUser == null) {
        return new ArrayList<>();
    }
    return spaceUserAuthManager.getPermissionsByRole(loginSpaceUser.getSpaceRole());
}
```

典型场景：`/spaceUser/delete`、`/spaceUser/edit`，body 里传的是**成员记录 id**。

- 先查出被操作的 `spaceUser`，拿到它的 `spaceId`；
- 再查**当前登录用户**在同一个空间里的 `spaceUser`；
- 如果登录用户不是该空间成员 → 空集合（无权限）；
- 否则按登录用户自己的 `spaceRole` 返回权限（例如成员管理的 `spaceUser:manage` 只有 `admin` 角色有）。

> 代码注释里也写了边界：如果目标成员所在的不是团队空间（理论上私有空间不该有 space_user 记录），这套逻辑可能让“管理员”也拿不到权限。

#### 第七步：没有 spaceId → 通过 pictureId 反查

```java
Long spaceId = authContext.getSpaceId();
if (spaceId == null) {
    Long pictureId = authContext.getPictureId();
    if (pictureId == null) {
        return ADMIN_PERMISSIONS;   // 连图片 id 都没有 → 默认放行
    }
    Picture picture = pictureService.lambdaQuery()
            .eq(Picture::getId, pictureId)
            .select(Picture::getId, Picture::getSpaceId, Picture::getUserId)
            .one();
    ThrowUtils.throwIf(picture == null, ErrorCode.NOT_FOUND_ERROR, "未找到图片信息");
    spaceId = picture.getSpaceId();

    if (spaceId == null) {
        // 公共图库图片
        if (picture.getUserId().equals(userId) || userService.isAdmin(loginUser)) {
            return ADMIN_PERMISSIONS;                       // 本人/管理员：全权限
        } else {
            return Collections.singletonList(SpaceUserPermissionConstant.PICTURE_VIEW); // 其他人：仅可查看
        }
    }
}
```

典型场景：`/picture/delete`、`/picture/edit`、`/picture/get/vo`，body/query 里只有 `id`，`getAuthContextByRequest` 会把它映射成 `pictureId`。

- 图片存在公共图库（`spaceId=null`）：本人/管理员全权限，其他人只有 `picture:view`。
- 图片在某个空间：拿到 `spaceId` 后继续走第八步。

#### 第八步：按空间类型计算权限

```java
Space space = spaceService.getById(spaceId);
ThrowUtils.throwIf(space == null, ErrorCode.NOT_FOUND_ERROR, "空间不存在");

if (space.getSpaceType() == SpaceTypeEnum.PRIVATE.getValue()) {
    if (space.getUserId().equals(userId) || userService.isAdmin(loginUser)) {
        return ADMIN_PERMISSIONS;   // 私有空间：本人或全局管理员
    } else {
        return new ArrayList<>();   // 其他人无任何权限
    }
} else {
    // 团队空间：查 space_user 角色
    spaceUser = spaceUserService.lambdaQuery()
            .eq(SpaceUser::getSpaceId, spaceId)
            .eq(SpaceUser::getUserId, userId)
            .one();
    if (spaceUser == null) {
        return new ArrayList<>();   // 非成员
    }
    return spaceUserAuthManager.getPermissionsByRole(spaceUser.getSpaceRole());
}
```

### 6.3 getPermissionList 完整决策流程图

```mermaid
flowchart TD
    A["getPermissionList(loginId, loginType)"] --> B{"loginType == space?"}
    B -- 否 --> Z1["返回空集合"]
    B -- 是 --> C["ADMIN_PERMISSIONS = admin 角色权限"]
    C --> D["从请求构建 SpaceUserAuthContext"]
    D --> E{"上下文所有字段为空?"}
    E -- 是 --> Z2["返回 ADMIN_PERMISSIONS<br/>(公共图库/无资源目标, 默认放行)"]
    E -- 否 --> F["从 Sa-Session 取 loginUser 与 userId"]
    F --> G{"body 里带了 spaceUser 对象?"}
    G -- 是 --> Z3["直接按 spaceUser.spaceRole 返回权限<br/>(信任客户端, 不查库)"]
    G -- 否 --> H{"有 spaceUserId?"}
    H -- 是 --> I["查目标 spaceUser → 得到 spaceId<br/>再查登录用户同空间成员"]
    I --> T1{"登录用户是成员?"}
    T1 -- 否 --> Z4["返回空集合"]
    T1 -- 是 --> Z5["按登录用户角色返回权限"]
    H -- 否 --> J{"有 spaceId?"}
    J -- 否 --> K{"有 pictureId?"}
    K -- 否 --> Z2
    K -- 是 --> L["查 Picture → 得到 spaceId"]
    L --> M{"图片在公共图库?"}
    M -- 是 --> N{"本人或全局管理员?"}
    N -- 是 --> Z2["返回 ADMIN_PERMISSIONS"]
    N -- 否 --> Z6["仅返回 picture:view"]
    M -- 否 --> O["spaceId = 图片.spaceId"]
    J -- 是 --> O
    O --> P["查 Space"]
    P --> Q{"私有空间?"}
    Q -- 是 --> R{"本人或全局管理员?"}
    R -- 是 --> Z2
    R -- 否 --> Z4
    Q -- 否 --> S["查 space_user(spaceId, userId)"]
    S --> U{"是成员?"}
    U -- 否 --> Z4
    U -- 是 --> Z5
```

### 6.4 getAuthContextByRequest：请求上下文是怎么来的

```mermaid
flowchart TD
    A["getAuthContextByRequest()"] --> B{"Content-Type == application/json?"}
    B -- 是 --> C["IoUtil.readUtf8(request.getInputStream())<br/>→ JSONUtil.toBean(body, SpaceUserAuthContext.class)"]
    B -- 否 --> D["request.getParameterMap() 取每参数第一个值<br/>→ BeanUtil.toBean(paramMap, SpaceUserAuthContext.class)"]
    C --> E{"id 不为空?"}
    D --> E
    E -- 是 --> F["按 URI 首段区分 id 语义"]
    F --> G["/picture/... → pictureId"]
    F --> H["/space/... → spaceId"]
    F --> I["/spaceUser/... → spaceUserId"]
    E -- 否 --> J["直接返回"]
    G --> J
    H --> J
    I --> J
```

关键代码：

```java
HttpServletRequest request =
    ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
String contentType = request.getHeader(Header.CONTENT_TYPE.getValue());

if (ContentType.JSON.getValue().equals(contentType)) {
    String body = IoUtil.readUtf8(request.getInputStream());   // 读取请求体
    authRequest = JSONUtil.toBean(body, SpaceUserAuthContext.class);
} else {
    Map<String, String> paramMap = new HashMap<>();
    request.getParameterMap().forEach((key, values) -> paramMap.put(key, values[0]));
    authRequest = BeanUtil.toBean(paramMap, SpaceUserAuthContext.class);
}

Long id = authRequest.getId();
if (ObjectUtil.isNotNull(id)) {
    String requestURI = request.getRequestURI();                  // /api/picture/get/vo
    String partURI = requestURI.replace(contextPath + "/", "");   // picture/get/vo
    String moduleName = StrUtil.subBefore(partURI, "/", false);   // picture
    switch (moduleName) {
        case "picture":   authRequest.setPictureId(id); break;
        case "space":     authRequest.setSpaceId(id);   break;
        case "spaceUser": authRequest.setSpaceUserId(id); break;
    }
}
```

设计要点：

1. **JSON 请求读 body**：Sa-Token 拦截器执行在 Spring 解析 `@RequestBody` 之前，所以这里先读了输入流。能重复读是因为 `HttpRequestWrapperFilter` 把请求包了一层（见第 9 章）。
2. **非 JSON 请求读参数表**：GET 查询串、multipart 表单字段都通过 `getParameterMap` 拿到。
3. **`id` 字段是“万能临时参数”**：因为前端 DTO 里普遍用 `id` 表示“目标资源”，这里按 URL 首段把它翻译成 `pictureId / spaceId / spaceUserId`。
4. `SpaceUserAuthContext` 还有 `picture / space / spaceUser` 三个对象字段，当前只有 `spaceUser` 分支被消费，`picture / space` 字段未参与判断。

### 6.5 isAllFieldsNull

```java
private boolean isAllFieldsNull(Object object) {
    if (object == null) return true;
    return Arrays.stream(ReflectUtil.getFields(object.getClass()))
            .map(field -> ReflectUtil.getFieldValue(object, field))
            .allMatch(ObjectUtil::isEmpty);
}
```

用反射遍历 `SpaceUserAuthContext` 的所有字段，全部为空才返回 true（`id` 翻译成具体字段后也会参与判断）。
这就是“没有资源目标 → 默认放行”的判定依据。

### 6.6 getRoleList：模拟实现

```java
@Override
public List<String> getRoleList(Object loginId, String loginType) {
    List<String> list = new ArrayList<>();
    list.add("admin");
    list.add("super-admin");
    return list;
}
```

这是 Sa-Token 官方示例里的“写死”写法，**不是真实业务角色**。
本项目没有使用 `orRole`，所以它暂时不影响任何接口；如果将来用 `@SaSpaceCheckPermission(orRole=...)`，这里必须改成按 `space_user` 表真实查询。

### 6.7 SpaceUserAuthManager：角色 → 权限码

```java
@Component
public class SpaceUserAuthManager {
    public static final SpaceUserAuthConfig SPACE_USER_AUTH_CONFIG;

    static {
        String json = ResourceUtil.readUtf8Str("biz/spaceUserAuthConfig.json");
        SPACE_USER_AUTH_CONFIG = JSONUtil.toBean(json, SpaceUserAuthConfig.class);
    }

    // 角色 key → 权限码列表
    public List<String> getPermissionsByRole(String spaceUserRole) {
        if (StrUtil.isBlank(spaceUserRole)) return new ArrayList<>();
        SpaceUserRole role = SPACE_USER_AUTH_CONFIG.getRoles().stream()
                .filter(r -> spaceUserRole.equals(r.getKey()))
                .findFirst().orElse(null);
        if (role == null) return new ArrayList<>();
        return role.getPermissions();
    }

    // 供 Controller 填充 VO 的 permissionList（业务侧计算，逻辑与 StpInterfaceImpl 类似但独立）
    public List<String> getPermissionList(Space space, User loginUser) { ... }
}
```

注意这里有两个同名但不同的方法：

| 方法 | 调用方 | 用途 |
| --- | --- | --- |
| `getPermissionsByRole(String)` | `StpInterfaceImpl`、自身 | 纯配置映射：角色 → 权限码 |
| `getPermissionList(Space, User)` | `SpaceController` / `PictureController` | 返回给前端的 `permissionList`，用于渲染按钮/菜单 |

`getPermissionList(Space, User)` 的规则与 `StpInterfaceImpl` 大体一致（公共/私有/团队），但入参是显式的 `space` 和 `loginUser`，不依赖请求上下文。

---

## 7. 业务逻辑：空间权限模型

### 7.1 数据模型

```mermaid
flowchart LR
    U[user 表<br/>userRole: user/admin/vip] -->|登录时写入| S[StpKit.SPACE 会话]
    S -->|鉴权时查询| SP[space 表<br/>spaceType: 0私有/1团队]
    S -->|团队空间| SU[space_user 表<br/>spaceRole: viewer/editor/admin]
    SU --> CFG[spaceUserAuthConfig.json<br/>角色 → 权限码]
    SP --> PIC[picture 表<br/>spaceId 为空=公共图库]
```

### 7.2 权限码定义

`SpaceUserPermissionConstant`（与 JSON 配置一一对应）：

| 权限码 | 含义 |
| --- | --- |
| `spaceUser:manage` | 成员管理（添加/移除/查询/改角色） |
| `picture:view` | 查看图片 |
| `picture:upload` | 上传图片 |
| `picture:edit` | 编辑图片 |
| `picture:delete` | 删除图片 |

### 7.3 角色 → 权限矩阵

| 空间角色 | `spaceUser:manage` | `picture:view` | `picture:upload` | `picture:edit` | `picture:delete` |
| --- | :-: | :-: | :-: | :-: | :-: |
| viewer（浏览者） | ❌ | ✅ | ❌ | ❌ | ❌ |
| editor（编辑者） | ❌ | ✅ | ✅ | ✅ | ✅ |
| admin（管理员） | ✅ | ✅ | ✅ | ✅ | ✅ |

### 7.4 三类场景权限结论表

| 场景 | 访问者 | getPermissionList 返回 |
| --- | --- | --- |
| 公共图库（无 spaceId） | 任意已登录用户 | ADMIN_PERMISSIONS（默认放行，业务层再过滤） |
| 公共图库图片 | 图片本人 / 全局管理员 | ADMIN_PERMISSIONS |
| 公共图库图片 | 其他用户 | 仅 `picture:view` |
| 私有空间 | 空间创建人 / 全局管理员 | ADMIN_PERMISSIONS |
| 私有空间 | 其他人 | 空集合 |
| 团队空间 | 成员 viewer | `[picture:view]` |
| 团队空间 | 成员 editor | `[picture:view, picture:upload, picture:edit, picture:delete]` |
| 团队空间 | 成员 admin | 全部 5 个权限码 |
| 团队空间 | 非成员 | 空集合 |

### 7.5 各接口如何拿到“上下文”

| 接口 | 请求携带 | 解析结果 | 校验的权限码 |
| --- | --- | --- | --- |
| `POST /picture/upload`（multipart） | `spaceId` 表单字段（可空） | 有 spaceId 走空间逻辑；空则默认放行 | `picture:upload` |
| `POST /picture/upload/url` | body `spaceId`（可空） | 同上 | `picture:upload` |
| `POST /picture/delete` | body `id` | `/picture` → `pictureId` | `picture:delete` |
| `GET /picture/get/vo` | query `id` | `pictureId` | `picture:view` |
| `POST /picture/list/page/vo` | body `spaceId`（可空） | 空 → 默认放行；有 → 空间逻辑 | `picture:view` |
| `POST /picture/edit` | body `id` | `pictureId` | `picture:edit` |
| `POST /picture/search/picture` | body `pictureId` | 直接字段 | `picture:view` |
| `POST /spaceUser/add` | body `spaceId` + `userId` | `spaceId`（userId 不在上下文中） | `spaceUser:manage` |
| `POST /spaceUser/delete` | body `id` | `/spaceUser` → `spaceUserId` | `spaceUser:manage` |
| `POST /spaceUser/edit` | body `id` | `spaceUserId` | `spaceUser:manage` |
| `POST /spaceUser/list` | body `spaceId` | `spaceId` | `spaceUser:manage` |

### 7.6 前端如何拿到自己的权限列表

`SpaceController.getSpaceVOById` 和 `PictureController.getPictureVOById` 会调用
`spaceUserAuthManager.getPermissionList(space, loginUser)`，把结果放进 VO 的 `permissionList` 字段返回。
前端据此决定“上传按钮 / 编辑按钮 / 删除按钮”是否展示。

```java
List<String> permissionList = spaceUserAuthManager.getPermissionList(space, loginUser);
spaceVO.setPermissionList(permissionList);
```

---

## 8. @AuthCheck（另一套鉴权）精讲

### 8.1 注解

```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AuthCheck {
    String mustRole() default "";
}
```

### 8.2 AuthInterceptor

```java
@Around("@annotation(authCheck)")
public Object doInterceptor(ProceedingJoinPoint joinPoint, AuthCheck authCheck) throws Throwable {
    String mustRole = authCheck.mustRole();
    User loginUser = userService.getLoginUser(request);   // 走 Spring Session！
    UserRoleEnum mustRoleEnum = UserRoleEnum.getEnumByValue(mustRole);
    if (mustRoleEnum == null) return joinPoint.proceed();  // 无要求，放行

    UserRoleEnum userRoleEnum = UserRoleEnum.getEnumByValue(loginUser.getUserRole());
    if (userRoleEnum == null) throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
    if (UserRoleEnum.ADMIN.equals(mustRoleEnum) && !UserRoleEnum.ADMIN.equals(userRoleEnum)) {
        throw new BusinessException(ErrorCode.NO_AUTH_ERROR);
    }
    return joinPoint.proceed();
}
```

两个细节：

1. 它读的是 **Spring Session**（`userService.getLoginUser(request)`），不是 Sa-Token 的 `satoken`。
2. 它实际只对 `mustRole = admin` 有强制效果；`mustRole = user` 等值只要用户角色合法就放行。

### 8.3 两套鉴权怎么配合

- `@AuthCheck(mustRole=ADMIN_ROLE)`：用户管理、空间更新/分页、图片审核/批量抓取、文件上传下载、空间分析排名等**管理员专属接口**。
- `@SaSpaceCheckPermission(...)`：图片上传/编辑/删除/查看、成员管理等**空间资源接口**。
- 有些接口两个注解都可能有（例如管理员接口通常不需要 Sa-Token 空间权限），使用时按资源语义选择。

---

## 9. 请求体可重读机制（RequestWrapper）

### 9.1 为什么需要

Sa-Token 拦截器在 Controller 之前执行，`StpInterfaceImpl` 需要读取 JSON body 来构建 `SpaceUserAuthContext`。
Servlet 的 `InputStream` 默认只能读一次，如果拦截器读完，Controller 的 `@RequestBody` 就会拿到空流。

### 9.2 实现

```java
@Order(1)
@Component
public class HttpRequestWrapperFilter implements Filter {
    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) {
        if (request instanceof HttpServletRequest) {
            String contentType = ((HttpServletRequest) request).getHeader(Header.CONTENT_TYPE.getValue());
            if (ContentType.JSON.getValue().equals(contentType)) {
                chain.doFilter(new RequestWrapper((HttpServletRequest) request), response);
            } else {
                chain.doFilter(request, response);
            }
        }
    }
}
```

`RequestWrapper` 在构造时把 body 读出来缓存成字符串，重写 `getInputStream()` / `getReader()`，之后每次读取都从缓存取。

执行顺序（Spring Boot 默认注册顺序 + 自定义 `@Order(1)`）：

```text
Servlet Filter（HttpRequestWrapperFilter）  →  Sa-Token 上下文 Filter（order=-104）  →  DispatcherServlet
  →  SaInterceptor（注解鉴权，读 body）  →  Controller（@RequestBody 再次读 body）
```

> ⚠️ 注意：过滤器只对 `Content-Type` **完全等于** `application/json` 的请求包装。
> 如果客户端发送 `application/json; charset=UTF-8`，包装不会生效，`getAuthContextByRequest` 也会走“参数表”分支拿不到 body 字段，
> 此时上下文可能为空 → 返回 `ADMIN_PERMISSIONS` 默认放行。对安全敏感接口，要么统一用标准 Content-Type，要么把判断改成 `contains("application/json")`。

---

## 10. 异常与统一返回

`GlobalExceptionHandler` 对 Sa-Token 异常做了兜底：

| 异常 | 业务码 | 说明 |
| --- | --- | --- |
| `NotLoginException` | 40100 | token 缺失/过期/失效 |
| `NotPermissionException` | 40101 | 权限码不满足 |
| `BusinessException` | 自定义 | 业务异常 |
| `RuntimeException` | 50000 | 系统异常 |

所以前端看到 `40100` 应跳登录，`40101` 应提示无权限。

---

## 11. 如何新增一个权限/角色

以新增权限码 `picture:download`（下载图片）为例：

1. 在 `spaceUserAuthConfig.json` 的 `permissions` 数组新增：

```json
{
  "key": "picture:download",
  "name": "下载图片",
  "description": "下载空间中的图片"
}
```

2. 在需要的角色（如 editor、admin）的 `permissions` 数组中加入 `"picture:download"`。
3. 在 `SpaceUserPermissionConstant` 中增加常量 `String PICTURE_DOWNLOAD = "picture:download";`。
4. 在目标接口上标注 `@SaSpaceCheckPermission(value = SpaceUserPermissionConstant.PICTURE_DOWNLOAD)`。
5. 重启应用（配置是类路径静态加载，改 JSON 后需重启）。

如果新增角色（如 `uploader`），同样在 `roles` 数组加一项，并确保 `SpaceRoleEnum` 有对应枚举（供校验使用）。

---

## 12. 常见问题 FAQ

### 12.1 为什么普通用户上传公开图片也能通过 PICTURE_UPLOAD？

因为上传公开图片时请求里没有 `spaceId / pictureId`，上下文全空 → `getPermissionList` 返回 `ADMIN_PERMISSIONS`，注解自然放行。
这是“默认放行 + 业务层过滤”的设计：公开图库属于公共资源，任何登录用户都可以上传。

### 12.2 Sa-Token 已经登录了，为什么 `@AuthCheck` 接口还报 40100？

`@AuthCheck` 读的是 Spring Session（`JSESSIONID`），不是 `satoken`。如果前端只保存了 `satoken` 而丢了 `JSESSIONID`，就会 40100。
登录接口会同时下发两个 Cookie，前端都要带上。

### 12.3 权限校验通过了，为什么 Controller 里 `getLoginUser` 还抛未登录？

Controller 里的 `userService.getLoginUser(request)` 同样走 Spring Session。两套登录态生命周期已统一：
Spring Session 与 Sa-Token 均为 30 天（`spring.session.timeout: 2592000s` 对齐 `sa-token.timeout`），正常情况下两者同时过期，不会再出现“注解通过但业务取不到用户”。
若仍出现该现象，请检查前端是否只携带了 `satoken` 而丢失 `JSESSIONID`（见 12.2）。

### 12.4 为什么每次鉴权都要查数据库？

`StpInterfaceImpl` 每次都从 Redis 取 session、再按需查 `picture / space / space_user`，Sa-Token 本身不缓存权限集合。
本项目数据量不大，可接受；如需优化，可加本地缓存并在角色变更时失效。

### 12.5 `spaceUserId` 分支为什么说“管理员在私有空间没有权限”？

（已修复）旧逻辑：该分支先查“目标成员在哪个空间”，再查“登录用户在该空间的 space_user 记录”，查不到就返回空权限。
私有空间不维护创建人的 space_user 记录，因此管理员/空间主人操作私有空间成员相关接口会 40101。
现逻辑：`loginSpaceUser == null`（非目标空间成员）时改走 `SpaceUserAuthManager.getPermissionList(space, loginUser)` 按空间类型统一判权——
私有空间的创建人或全局管理员返回全部权限，团队空间仍按成员角色（非成员返回空权限）。

### 12.6 请求体里塞一个 `spaceUser` 对象会被信任吗？

会。`getPermissionList` 对 `authContext.getSpaceUser()` 不查库直接使用。当前没有接口依赖此特性，但新增接口时不要暴露这个入口。

### 12.7 `getRoleList` 写死 admin/super-admin 有什么影响？

目前没有任何 `orRole` 使用点，所以无影响。一旦使用 `@SaSpaceCheckPermission(orRole=...)`，必须改为真实角色查询，否则所有用户都会拥有 admin/super-admin 角色。

### 12.8 Redis 版本有要求吗？

`sa-token-redis-template` 1.46.0 的 `setStringAndKeepTTL` 使用 Redis `SET ... KEEPTTL`（Redis 6.0+）。
本地 Redis < 6 时登录会报 `Redis ERR syntax error`（返回 50000），`httpTest/_setup.http` 头部有说明。

### 12.9 代码里还有哪些已知不一致/隐患？

以下是基于当前代码的观察，建议结合实际测试确认：

1. **Content-Type 带 charset 时上下文可能解析不到**：`HttpRequestWrapperFilter` 和 `getAuthContextByRequest` 都用精确 `equals("application/json")`，带 `; charset=UTF-8` 的请求不会被包装/解析，可能退化为“默认放行”。
2. **部分 Service 方法仍保留旧的“空间创建人”校验**：`PictureServiceImpl.editPictureByBatch`、`searchPictureByColor`、`listPictureVOByPage(spaceId 非空)` 对非管理员仍要求 `space.userId == loginUser.id`，与团队空间角色模型（editor/viewer 可访问）不一致，团队成员的批量编辑/列表/颜色搜索可能被 40101 拦截。
3. **另一部分 Service 的归属校验被注释**：`uploadPicture` / `deletePicture` / `editPicture` / `createPictureOutPaintingTask` 里 `checkPictureAuth` 已被注释，安全完全依赖注解层，一旦上下文解析异常（如上面 charset 问题）可能导致越权。
4. **Session 过期时间不一致（已修复）**：`spring.session.timeout` 已从 120 分钟调整为 2592000s（30 天），与 `sa-token.timeout` 对齐。
5. **无权限缓存**：每次请求都查库。

---

## 13. 附录：用 httpTest 验证权限模型

`httpTest/_setup.http` 准备了一套标准账号：

| 账号 | 身份 |
| --- | --- |
| kimoju | 全局管理员 |
| kimo_test_20260811 | 普通用户、团队空间创建人 |
| kimo_editor_20260827 | 团队 editor |
| kimo_viewer_20260827 | 团队 viewer |
| kimo_outsider_20260827 | 非团队成员 |

`httpTest/picture.http` 覆盖了：

- 未登录访问 → 40100
- 管理员/本人/editor 上传、编辑、删除成功
- viewer 上传/编辑/删除 → 40101
- outsider 一切空间操作 → 40101
- 公开图库他人仅可查看
- 私有空间他人无权限

可结合本文档的权限矩阵逐条对照。

---

## 附：本文档涉及的关键源码位置

- `manager/auth/StpInterfaceImpl.java`
- `manager/auth/StpKit.java`
- `manager/auth/SpaceUserAuthManager.java`
- `manager/auth/SpaceUserAuthContext.java`
- `manager/auth/annotation/SaTokenConfigure.java`
- `manager/auth/annotation/SaSpaceCheckPermission.java`
- `manager/auth/model/SpaceUserPermissionConstant.java`
- `resources/biz/spaceUserAuthConfig.json`
- `service/impl/UserServiceImpl.java`（登录/登出）
- `aop/AuthInterceptor.java`、`annotation/AuthCheck.java`
- `config/RequestWrapper.java`、`config/HttpRequestWrapperFilter.java`
- `exception/GlobalExceptionHandler.java`
