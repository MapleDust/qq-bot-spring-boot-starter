# qq-bot-spring-boot-starter

基于 QQ 机器人 API v2 的 Spring Boot Starter：WebSocket 网关接入、消息日志、注解式消息监听、消息发送封装。

[![Maven Central](https://img.shields.io/maven-central/v/top.fcidd/qq-bot-spring-boot-starter?label=Maven%20Central)](https://central.sonatype.com/artifact/top.fcidd/qq-bot-spring-boot-starter)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](https://www.apache.org/licenses/LICENSE-2.0)
[![Java](https://img.shields.io/badge/Java-25%2B-orange.svg)](https://openjdk.org/projects/jdk/25/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1%2B-6DB33F.svg)](https://spring.io/projects/spring-boot)

## 一、安装

已发布到 Maven Central，坐标 `top.fcidd:qq-bot-spring-boot-starter`，推荐使用最新版本2.1.0

**Gradle（Kotlin DSL）**

```kotlin
dependencies {
    implementation("top.fcidd:qq-bot-spring-boot-starter:2.1.0")
}
```

**Gradle（Groovy）**

```groovy
dependencies {
    implementation 'top.fcidd:qq-bot-spring-boot-starter:2.1.0'
}
```

**Maven**

```xml
<dependency>
    <groupId>top.fcidd</groupId>
    <artifactId>qq-bot-spring-boot-starter</artifactId>
    <version>2.1.0</version>
</dependency>
```

环境要求：**JDK 25+**、**Spring Boot 4.1.x**。starter 通过 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 自动装配，全部版本可在 [Maven Central](https://central.sonatype.com/artifact/top.fcidd/qq-bot-spring-boot-starter/versions) 查看。

### 在启动类上添加 `@EnableQQBot`

引入依赖后，**需要在 Spring Boot 启动类上添加 `@EnableQQBot`**，显式启用 QQ 机器人自动装配（导入 `QQBotAutoConfiguration`，注册网关客户端、事件处理、消息发送、注解监听等全部 Bean）：

```java
import org.springframework.boot.autoconfigure.SpringBootApplication;
import top.fcidd.qqbot.starter.annotation.EnableQQBot;

@SpringBootApplication
@EnableQQBot                     // 必须：启用 QQ 机器人自动装配
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
```

不加该注解时，若自动装配未生效，网关不会连接、消息监听不会生效（日志中看不到 `收到 READY`）。

## 二、配置

```yaml
qq:
  bot:
    app-id: 你的AppID
    app-secret: 你的AppSecret
    # 事件订阅位掩码，33554432 = 1 << 25 (GROUP_AND_C2C_EVENT)
    # 覆盖单聊 C2C_MESSAGE_CREATE、群聊@机器人 GROUP_AT_MESSAGE_CREATE、群聊全量 GROUP_MESSAGE_CREATE
    intents: 33554432
    auto-start: true          # 应用就绪后自动连接网关
    reconnect-delay-ms: 3000  # 断线重连间隔
```

应用启动后会自动拉取 access_token、连接 gateway、鉴权并在日志中打出 `收到 READY`。

## 三、注解式监听

前提：启动类已添加 `@EnableQQBot`。

```java
import lombok.extern.log4j.Log4j2;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import top.fcidd.qqbot.starter.annotation.QQBotListener;
import top.fcidd.qqbot.starter.annotation.QQBotMessage;
import top.fcidd.qqbot.starter.dispatch.MessageEventType;
import top.fcidd.qqbot.starter.model.message.MessagePayload;

/**
 * 演示用监听器，仅在 {@code qq.bot.demo-listener=true} 时启用。
 * <p>
 * 群内 @机器人 发送 {@code /ping} 回复 {@code pong}；
 * 私聊消息原样回显，用于验证「注解监听 + 自动回复」链路。
 */
@Log4j2
@QQBotListener
@ConditionalOnProperty(prefix = "qq.bot", name = "demo-listener", havingValue = "true")
public class DemoBotListener {

    /** 三类场景（群@、群全量、单聊）统一回复；一个方法可挂多个指令 */
    @QQBotMessage({"/ping", "/p"})
    public String ping() {
        log.info("收到 /ping 或 /p 指令");
        return "pong";
    }

    /** 只在群聊场景生效 */
    @QQBotMessage(value = "/echo", type = {MessageEventType.GROUP_AT, MessageEventType.GROUP_MESSAGE})
    public String echo(String args) {
        return args.isBlank() ? "用法：/echo 内容" : args;
    }

    /** 只在单聊场景生效 */
    @QQBotMessage(type = MessageEventType.C2C)
    public String echoPrivate(MessagePayload message) {
        String content = message.getContent() == null ? "" : message.getContent().trim();
        return "收到：" + content;
    }

    /** 只在群聊全量消息场景生效（需群主开启「接收所有消息」） */
    @QQBotMessage(value = "测试", type = MessageEventType.GROUP_MESSAGE)
    public String groupMessage() {
        return "收到测试";
    }

    /** 统一消息体自动判断场景：群聊 / 单聊都可用 */
    @QQBotMessage("/scene")
    public String scene(MessagePayload message) {
        return "当前场景：" + message.sceneLabel();
    }

    /** 无返回值 */
    @QQBotMessage("/search")
    public void search(String args,MessagePayload messagePayload){
        //可以注入 QQBotMessageSender 主动发送
    }
}
```

`@QQBotMessage` 属性：

| 属性 | 类型 | 默认值 | 含义 |
|---|---|---|---|
| `value` | `String[]` | `{}` | 指令前缀，可填多个（命中任意一个即触发，且只触发一次）；空数组表示匹配该场景下的全部消息。单个指令仍可简写 `@QQBotMessage("/ping")` |
| `ignoreCase` | `boolean` | `true` | 指令匹配是否忽略大小写 |
| `type` | `MessageEventType[]` | `{GROUP_AT, GROUP_MESSAGE, C2C}` | 生效的消息场景，可多选；重复声明的场景会自动去重 |

- 多个指令写法：

```java
@QQBotMessage({"/help", "/h", "/?"})            // 三个指令命中同一个方法
public String help() { return "帮助"; }

@QQBotMessage(value = {"/echo", "/e"}, type = MessageEventType.C2C)
public String echo(String args) { return args.isBlank() ? "用法：/echo 内容" : args; }
```

多个指令里若有一条是另一条的前缀（例如 `{"/say", "/say 你好"}`），同一条消息**只会执行一次**，`String` 参数按最先命中的那条指令截取；空串与首尾空白会被自动忽略、重复指令自动去重。

- 默认 `type` 包含三类场景，等于把原来 `@GroupAtMessage`、`@GroupMessage`、`@C2CMessage` 的功能合并到了一个注解上。
- 只监听部分场景时用 `type` 限定，例如 `type = MessageEventType.C2C`、`type = {GROUP_AT, GROUP_MESSAGE}`。
- 方法参数统一为 `MessagePayload`（群聊/单聊字段超集），三类场景通用；群聊还是单聊用 `message.isGroup()` / `message.isC2C()` / `message.sceneLabel()` 自动判断，不需要再声明两个类型。

**旧注解兼容**：`@GroupAtMessage`、`@GroupMessage`、`@C2CMessage` 已标记为 `@Deprecated`，仍可正常使用；同一个方法上同时标注多个旧注解时，现在会按各注解声明的场景全部注册（以前是互斥的 `if/else`，只会注册其中一个）。

### 方法参数（可选，最多 4 个，类型任意组合）

| 参数类型 | 含义 |
|---|---|
| `MessagePayload` / `Object` | 统一消息事件体（消息 ID、发送者、内容、群 openid、附件、mentions 等），群聊/单聊自动判断 |
| `BotEvent` | 原始网关事件（含 `op`、`t`、`s`、`d`） |
| `QQBotMessageSender` | 消息发送器，可直接调用 |
| `String` | 指令之后的参数（未配置指令时为整条消息内容，已去首尾空白） |

### 返回值

- 返回 `String` 且非空：自动作为**被动回复**发给消息来源（群消息回群、单聊回用户）。
- 返回 `void`：由你在方法内自行调用发送器。

### 指令匹配规则

- `value` 为空数组（默认）：匹配该场景下的全部消息。
- `value` 可写多个指令，命中任意一个即触发；多个指令同时命中时也只执行一次，见上文说明。
- 否则按**前缀**匹配并做边界判断：`/ping` 命中 `/ping`、`/ping 参数`、`/ping?`，不命中 `/pingpong`。
- `ignoreCase = true`（默认）时忽略大小写；中文指令同样按前缀匹配。
- 一个事件可以命中多个方法（例如精确指令 + 通配监听），都会被执行。

处理器在弹性线程池（`boundedElastic`）中执行，方法内可以安全地做阻塞调用。

## 四、发送消息

注入 `QQBotMessageSender` 即可：

```java
@Service
public class MyService {
    private final QQBotMessageSender sender;

    public MyService(QQBotMessageSender sender) { this.sender = sender; }

    // 被动回复：自动判断群聊/单聊，自动带 msg_id 并自增 msg_seq
    public void reply(MessagePayload message) {
        sender.reply(message, "收到你的消息");   // 群消息回群，单聊回用户
    }

    // 主动消息（受平台频控，用户可关闭接收）
    public void broadcast(String groupOpenid) {
        sender.sendGroupMessage(groupOpenid, "公告内容");
    }

    public void notifyUser(String userOpenid) {
        sender.sendC2CMessage(userOpenid, "私聊通知");
    }

    // 响应式调用（Mono<SendResult>）
    public Mono<SendResult> async(String groupOpenid) {
        return sender.sendGroupMessageAsync(groupOpenid, "异步发送");
    }
}
```

`SendResult` 包含 `success`、`httpStatus`、`messageId`、`code`、`message`、`raw`，失败原因可直接用于排查。

### 平台限制（务必注意）

| 场景 | 被动回复有效期 | 单条消息可回复次数 |
|---|---|---|
| 群聊 | 5 分钟 | 5 次 |
| 单聊 | 60 分钟 | 4 次 |

- 超过有效期或次数，被动回复会失败，需要改用主动消息（受频控限制）。
- 同一 `msg_id` 可能被平台重复推送，回复时建议自行按 `msg_id` 去重。
- 群聊全量消息 `GROUP_MESSAGE_CREATE` 只在群主给机器人开启「获取群内全部消息」后才会推送，排查方法见下一节。

## 五、群全量消息收不到怎么排查

`GROUP_MESSAGE_CREATE` 与 `GROUP_AT_MESSAGE_CREATE` 共用同一个 intent（`GROUP_AND_C2C_EVENT 1<<25`），代码不需要额外订阅；收不到几乎都是 QQ 群侧开关没开。

**第一步：群主在手机 QQ 里放开权限（必须由群主操作，需最新版 iOS/Android QQ）**

1. 群设置 → 群成员列表里点机器人头像 → 进入机器人资料页；
2. 点右上角「设置」；
3. 「机器人可获取的群聊消息范围」选择**「获取群内全部消息」**（另有「获取@机器人的最近10条消息」「仅获取@机器人的消息」两个选项，都不推送全量消息）；
4. 如需机器人主动发言，再打开「机器人主动在群聊内发言」。

注意不是「机器人权限设置」那一项。个人主体机器人只能加入自己是群主/管理员的群。

**第二步：看日志判断是哪一环断的**

| 日志现象 | 结论 |
|---|---|
| 群里发了非 @ 的普通消息，日志连 `收到网关事件 op=0, t=GROUP_MESSAGE_CREATE` 都没有 | 平台没推送，属于群侧开关没开或机器人不在该群 |
| 有 `收到网关事件 ... GROUP_MESSAGE_CREATE`，但没有 `[群聊全量消息] ...` 明细 | 代码侧问题，把该行原始事件发出来排查 |
| 出现 `[群状态] 群消息接收开关：开启` | 群主刚放开了权限，之后的全量消息才会开始推送 |

**第三步：直接查机器人在群内的状态（硬证据）**

```java
@Autowired
private QQBotGroupApi groupApi;

// group_openid 可从任意群消息事件（如 @机器人 收到的消息）的 group_openid 字段获取
BotState state = groupApi.getBotState("群openid");
log.info(state.describe());
// 输出形如：群内角色=member，入群时间=...，可接收主动推送=false，消息范围=获取群内全部消息（群全量消息已开启）

boolean receiveAll = groupApi.isReceiveAllMessages("群openid");
```

对应接口 `GET /v2/groups/{group_openid}/bot_state`，`recv_msg_setting` 取值：`all`（群内全部消息）、`only_mention`（仅 @机器人）、`mention_and_context`（@机器人及上下文）。该接口部分机器人需要白名单权限，返回 `11253 应用无接口访问权限` 时只能靠第一步的开关状态判断。

### 全量模式下「@机器人」的消息怎么区分

开启全量后，群内**每一条**消息（包括 @机器人 的）都会以 `GROUP_MESSAGE_CREATE` 推送，事件名本身不再能说明“是否 @ 了机器人”。因此本 starter 的归类规则是：

- `GROUP_AT_MESSAGE_CREATE` → 一定按「群聊@机器人」处理；
- `GROUP_MESSAGE_CREATE` → 看 `mentions[].is_you`：为 `true` 即本条消息 @ 了本机器人，按「群聊@机器人」分发；否则按「群聊全量消息」分发。

带来的效果：

- @机器人 的 `/ping` 在全量模式下也会命中 `@QQBotMessage("/ping")` 并自动回复（以前只认事件名，会误判为全量消息而“不回复”）；
- 同一条消息若被平台同时以两种事件推送，只分发一次（按 `消息ID + 场景` 去重），不会重复回复、不会多消耗被动回复次数；
- 若开头带 `<@xxx>` 这类 @机器人 标记，匹配指令前会先剥掉，保证 `/ping` 仍能匹配；
- 日志同时给出判定结果与原始事件名，便于核对：

```
[群聊@机器人]（全量模式下收到，按@机器人处理） 事件类型=GROUP_MESSAGE_CREATE ... @成员=1人机器人(@我)
```

## 六、断线重连

网关客户端内置自动重连，以下情况都会触发，不需要业务侧干预：

| 触发条件 | 说明 |
|---|---|
| 连接结束 / 异常 | WebSocket 断开、握手失败、连接建立异常 |
| 服务端 `op=7` RECONNECT | 平台主动要求重连，按需 Resume（保留 `session_id` 与 `seq`） |
| 服务端 `op=9` INVALID_SESSION | 清空 `session_id` / `seq`，重新 Identify |
| 心跳超时 | 心跳发出后 2 个间隔内没收到 `op=11` 应答，判定连接已死 |
| 长时间无入站消息 | 超过 3 个心跳间隔没有任何入站报文，判定半开连接假死 |
| 无活动连接 | 存活探测发现没有会话也没有排队中的重连，主动补一次 |

- 退避策略：`qq.bot.reconnect-delay-ms`（默认 3000）起，按 3s → 6s → 12s … 指数翻倍，上限 60 秒；连上并收到 `READY` 后计数清零。
- 存活探测每 5 秒执行一次，日志形如：

```
连接存活探测已启动，周期 5000 ms
3000 ms 后执行第 1 次重连
开始第 1 次重连
收到 READY，session_id = ...，机器人已上线
已 123750 ms 未收到任何网关消息（心跳间隔 41250 ms），判定连接已断开，强制重连
```

- 重连期间不会并发建连（有建连中标记与重连任务去重），因此不会出现两个连接同时在线把事件分流的情况；但仍建议只部署一个实例。

## 七、日志

收到三类消息事件时会打印明细（INFO）：

```
[群聊@机器人] 事件类型=GROUP_AT_MESSAGE_CREATE 序号s=12 消息ID=ROBOT1.0_... 群openid=C9F7... 发送者=小明(member_openid=..., 身份=成员(member)) 类型=0(文本) 内容="/ping" 附件=无 @成员=无 时间=...
[单聊] 事件类型=C2C_MESSAGE_CREATE 序号s=13 消息ID=ROBOT1.0_... 发送者=小红(user_openid=E8F2...) 类型=0(文本) 内容="测试" 附件=无 时间=...
```

消息事件行不再重复打印 `事件ID`（网关报文顶层没有 id，真实 id 就是 `消息ID` 那一段）；`[群状态]` 行仍保留 `事件ID`。

附件 URL 带鉴权参数，所以日志只打印类型/文件名/尺寸/大小，不落 URL。

## 八、日志（Log4j2）

**写日志只需要在类上加一个 `@Log4j2`，不需要再写 `LoggerFactory`、不需要额外配置、不需要额外加依赖。**

```java
@Log4j2
@Component
public class MyBotListener {

    @QQBotMessage("/ping")
    public String ping() {
        log.info("收到 ping");        // 直接用 log，不用自己声明 Logger
        return "pong";
    }
}
```

Lombok 会自动生成 `private static final org.apache.logging.log4j.Logger log = LogManager.getLogger(...)`，直接用 `log.info(...)` 即可。

**不需要**自己声明 Logger，也**不需要**加日志依赖或写日志配置文件——Spring Boot 默认的日志栈里已有 `log4j-api` 与 `log4j-to-slf4j`，Log4j2 API 调用会被桥接到 Spring Boot 的日志实现正常输出（本项目实测 INFO 正常打印）。

日志级别沿用 Spring Boot 标准配置：

```yaml
logging:
  level:
    top.fcidd.qqbot: info     # 想看更详细可调 debug
```

全部 11 个类都已使用 `@Log4j2`：`AccessTokenProvider`、`QQBotWebSocketClient`、`QQBotAutoConfiguration`、`QQBotStarterBootstrap`、`EventHandler`、`MessageEventLogger`、`MessageEventDispatcher`、`MessageHandlerRegistry`、`QQBotMessageSender`、`QQBotGroupApi`、`DemoBotListener`。

输出样例：

```
2026-11-20T23:08:04.277+08:00  INFO 23952 --- [qq-bot-spring-boot-starter] [main] t.f.q.s.a.QQBotWebSocketClient : 连接存活探测已启动，周期 5000 ms
2026-11-20T23:08:05.454+08:00  INFO 23952 --- [qq-bot-spring-boot-starter] [ctor-http-nio-3] t.f.q.s.a.AccessTokenProvider : access_token 获取成功，expires_in = 6211 s
```

补充：如果哪天把 Spring Boot 默认的 Logback 换成 Log4j2 原生实现（排除 `spring-boot-starter-logging` 并引入 `spring-boot-starter-log4j2`），那才需要额外提供一份 `log4j2.xml`——因为 Log4j2 无配置时默认只打 ERROR。当前项目不需要这一步。


## 九、其它

- 网关事件仍会通过 `ApplicationEventPublisher` 发布 `BotEvent`，需要原始事件时可 `@EventListener` 监听。
- 内置 `DemoBotListener` 仅在 `qq.bot.demo-listener=true` 时启用：群内 `/ping` 回 `pong`，私聊回显，用于自测链路。

## 十、稳定性修复记录

本轮排查共修复 8 处缺陷，均已在代码中落地并通过 `gradlew build` 与实机跑通：

| # | 问题 | 修复 |
|---|---|---|
| 1 | 建连/握手没有超时，连不上时永远卡在“建连中”，存活探测见到 `connecting=true` 就跳过，结果进程活着但一直离线 | 给 `HttpClient` 配 `CONNECT_TIMEOUT_MILLIS=10s`、`responseTimeout=20s`（握手超时） |
| 2 | 单个事件处理抛异常会打断 `session.receive()` 流，被当成连接故障而整条断开 | `EventHandler.onRawEvent` 对“日志打印 / 注解分发 / 事件发布”三段分别 try-catch，单条事件出错只记 ERROR |
| 3 | 调度器 `final` 且 `stop()` 后不重建，`start()` 无法二次启动；调度器关闭后还抛 `RejectedExecutionException` | 调度器改 `volatile` + 按需重建（守护线程 `qqbot-gateway-scheduler`）；`scheduleReconnect` / `startWatchdog` 捕获拒绝异常并撤销排队标记 |
| 4 | `stop()` 未复位 `connecting` / `reconnectScheduled`，且调度器可能为 `null` | `stop()` 复位两个标记、判空后再 `shutdown()` |
| 5 | 旧连接的收尾动作会把新连接的 `outbound` 与心跳清掉（重启 / 快速重连时踩到） | 每条连接独占一个出站队列，`doFinally` 用队列身份判断，“旧连接”直接忽略清理 |
| 6 | `EventHandler` 对每个控制帧都打 INFO，心跳应答每 41 秒一条刷屏 | `op=0`（Dispatch）打 INFO，其余（Hello / 心跳应答）降为 DEBUG |
| 7 | 被动回复 `msg_seq` 计数在超过 2000 条时整表 `clear()`，会把正在回复的 `msg_id` 序号归零，重复 `msg_seq` 会被平台去重丢消息 | 改 `LinkedHashMap` 有序淘汰最旧条目，并加 `synchronized` |
| 8 | 应用关闭时没有关闭钩子，`stop()` 永不被调用，残留连接与调度线程 | `QQBotStarterBootstrap` 监听 `ContextClosedEvent`，调用 `webSocketClient.stop()` |

另外两点易踩坑的行为变化：

- 日志里不再出现 `收到网关事件 op=10 / op=11`（已降为 DEBUG），Hello 仍有独立的 `收到 Hello，heartbeat_interval = ...` INFO；想看控制帧把 `logging.level.top.fcidd.qqbot` 调成 `debug`。
- 想覆盖默认的网关客户端或事件处理器，现在直接自己声明 `QQBotWebSocketClient` / `EventHandler` 类型的 Bean 即可，自动配置会退让（`@ConditionalOnMissingBean`）。

另外，消息体已合并：原 `GroupMessagePayload` 与 `C2CMessagePayload` 统一为 `MessagePayload`（字段超集），群聊/单聊由 `isGroup()` / `isC2C()` / `sceneLabel()` 自动判断；被动回复统一用 `sender.reply(message, content)` / `sender.replyAsync(...)`，会按场景自动选择群聊或单聊接口。原 `replyGroup` / `replyC2C` 已移除。

## 十一、缺陷修复与性能优化记录（内存 / CPU）

第二轮做的是「逐条消息路径」的开销梳理，目标是同一条消息从网关到业务只做一遍工作，并且线程与队列都有上限。

| # | 问题 | 影响 | 修复 |
|---|---|---|---|
| 1 | 同一条消息的 `d` 被 Jackson `convertValue` 转换 3 次（日志 1 次 + 分发 1 次，`convertValue` 是“序列化整棵树再反序列化”的往返） | 大报文（卡片/聊天记录）下 CPU 与临时对象直接翻 3 倍，GC 压力明显 | `BotEvent#messagePayload()` 做一次性解析并缓存（双重检查锁），日志与分发共用同一个 `MessagePayload`；解析失败也缓存 null，避免反复重试 |
| 2 | INFO 关闭时仍然解析消息体、拼完整行日志 | 生产把级别调到 WARN 后依旧白烧 CPU | `MessageEventLogger.handle()` 顶部 `if (!log.isInfoEnabled()) return;` |
| 3 | 每个消息事件都打一条 `收到网关事件 op=0, ...`，与消息明细重复；控制帧也 `publishEvent` | 日志量翻倍，心跳帧还要走一遍 Spring 事件广播 | 只有“未知 Dispatch 事件”打 INFO，其余 DEBUG；`op != 0` 不再发布 Spring 事件 |
| 4 | 处理器线程池用全局 `Schedulers.boundedElastic()`，队列无上限 | 回复变慢时任务无限堆积，内存无界增长 | 改 `newBoundedElastic(max(4, CPU*4), 512, "qqbot-message-worker", 60s)`，队列满时丢弃并 WARN，容器关闭 `destroy()` 释放 |
| 5 | 每次重连都 `WebClient.builder().build()` 新建 HTTP 客户端 | 连接池、缓冲区、EventLoop 选型反复创建 | 构造时建一个 `apiClient` 复用 |
| 6 | `startHeartbeat()` 在 `stop()` 之后调 `scheduleAtFixedRate` 抛未捕获 `RejectedExecutionException`；`stop()` 不清 `session_id` / `seq` | 关闭阶段日志里冒异常；同进程重启拿失效 session 做无意义 Resume | 捕获并 WARN；`stop()` 清空会话状态并 `shutdownNow()` |
| 7 | 单聊事件没有去重 | 平台重复推送同一 `msg_id` 时会重复回复，白耗 4 次被动回复额度 | 与群聊一致，按 `消息ID|C2C` 去重 |
| 8 | 监听器扫描是“首条消息惰性触发”，反射扫描落在 Netty IO 线程上 | 第一条消息响应抖动，且异常只会出现在业务日志里 | `MessageHandlerRegistry implements SmartInitializingSingleton`，容器就绪时（main 线程）就扫描完 |
| 9 | 指令匹配对每个处理器各 `trim()` 一次内容 | N 个处理器 = N 次字符串分配 | 每条消息只规范空白一次（`String#strip`），处理器走 `matchesPrepared` / `extractArgsPrepared` 快路径 |
| 10 | WebSocket 单帧上限是 Reactor Netty 默认 64KB | 长文本、富媒体、结构化卡片报文超限直接报错断连（表现为偶发掉线） | `WebsocketClientSpec.maxFramePayloadLength` 放宽到 1MB |
| 11 | 日志字符串由多次 `replace` + `StringJoiner` + `List<String>` 拼成 | 每条消息十几次中间字符串 | `describeContent` 单遍扫描（截断 300 字符 + 转义），附件与 @成员改 `StringBuilder`，`事件ID` 去掉 |

行为变化：日志消息行不再有 `事件ID=`（真实 id 在 `消息ID=`），内容超过 300 字符仍是截断打印；处理器线程池队列满时会丢弃并有 WARN 日志，属于保护性设计。

回归情况：`gradlew build` 通过（含新增的「重复单聊推送只分发一次」「payload 只解析一次」等用例），并在 18102 端口实际连上正式网关跑通 `收到 READY` 与启动期处理器扫描。
