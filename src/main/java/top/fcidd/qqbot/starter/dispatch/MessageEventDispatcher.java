package top.fcidd.qqbot.starter.dispatch;

import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.DisposableBean;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;
import top.fcidd.qqbot.starter.event.BotEvent;
import top.fcidd.qqbot.starter.event.MessageEventLogger;
import top.fcidd.qqbot.starter.model.message.MessagePayload;
import top.fcidd.qqbot.starter.sender.QQBotMessageSender;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;

/**
 * 把网关消息事件分发给注解声明的处理方法。
 * <p>
 * 处理方法的调用被投递到专用弹性线程池（有界队列），避免阻塞 Netty 事件循环；
 * 方法返回非空 {@link String} 时，会自动作为被动回复发送给消息来源。
 */
@Log4j2
public class MessageEventDispatcher implements DisposableBean {

    /** 处理器线程数上限：被动回复是阻塞调用，按 CPU 核数的 4 倍封顶，避免线程无限膨胀 */
    private static final int WORKER_THREADS = Math.max(4, Runtime.getRuntime().availableProcessors() * 4);
    /** 待处理任务队列上限：消息洪峰时丢弃并告警，不让内存无界增长 */
    private static final int WORKER_QUEUE_CAPACITY = 512;
    /** 空闲线程回收时间 */
    private static final Duration WORKER_TTL = Duration.ofSeconds(60);

    /** 已分发过的 “消息ID|场景”，用于丢弃同一消息的重复推送（全量模式下同一条 @消息可能被推送两次） */
    private static final int MAX_DISPATCH_MEMO = 600;

    /** 处理器执行线程池：有界，可安全执行阻塞式发送消息 */
    private final Scheduler scheduler;
    private final MessageHandlerRegistry registry;
    private final QQBotMessageSender sender;
    private final Map<String, Boolean> dispatchedMemo = new LinkedHashMap<>();

    public MessageEventDispatcher(MessageHandlerRegistry registry, QQBotMessageSender sender) {
        this(registry, sender, Schedulers.newBoundedElastic(
                WORKER_THREADS, WORKER_QUEUE_CAPACITY, "qqbot-message-worker", (int) WORKER_TTL.toSeconds(), true));
    }

    MessageEventDispatcher(MessageHandlerRegistry registry, QQBotMessageSender sender, Scheduler scheduler) {
        this.registry = registry;
        this.sender = sender;
        this.scheduler = scheduler;
    }

    /**
     * 分发一条网关事件，不是消息事件时直接忽略。
     */
    public void dispatch(BotEvent event) {
        if (event == null || event.getOp() == null || event.getOp() != 0
                || event.getT() == null || event.getD() == null) {
            return;
        }
        switch (event.getT()) {
            case MessageEventLogger.GROUP_AT_MESSAGE_CREATE -> dispatchGroupEvent(event, true);
            case MessageEventLogger.GROUP_MESSAGE_CREATE -> dispatchGroupEvent(event, false);
            case MessageEventLogger.C2C_MESSAGE_CREATE -> dispatchC2CEvent(event);
            default -> {
            }
        }
    }

    private void dispatchGroupEvent(BotEvent event, boolean fromAtEvent) {
        MessagePayload payload = event.messagePayload();
        if (payload == null) {
            return;
        }
        // 全量模式（GROUP_MESSAGE_CREATE）下 @机器人 的消息也在全量事件里推送，
        // 必须按 mentions[].is_you 判断场景，否则 @消息只会走全量处理器、@处理器不触发（表现为“不回复”）
        boolean atBot = fromAtEvent || payload.mentionsBot();
        MessageEventType type = atBot ? MessageEventType.GROUP_AT : MessageEventType.GROUP_MESSAGE;
        List<ListenerDefinition> definitions = registry.handlers(type);
        if (definitions.isEmpty()) {
            return;
        }
        if (!markDispatched(payload.getId(), type)) {
            log.debug("同一条消息的 {} 场景已分发过，忽略重复推送，消息ID={}", type, payload.getId());
            return;
        }
        String content = atBot ? stripLeadingMention(payload.getContent()) : payload.getContent();
        // 每条消息只规范化一次空白，后续所有处理器与参数提取都复用
        content = content == null ? null : content.strip();
        for (ListenerDefinition definition : definitions) {
            String matched = definition.match(content);
            if (matched == null) {
                continue;
            }
            submit(definition, payload, content, matched, event);
        }
    }

    /**
     * 去掉消息开头可能存在的 “&lt;@xxx&gt;” @机器人标记，保证指令能匹配上。
     * 只在已确认本条消息 @ 了本机器人时调用，避免误伤 @ 其他成员的普通消息。
     */
    private static String stripLeadingMention(String content) {
        if (content == null) {
            return null;
        }
        if (!content.startsWith("<@") && !content.startsWith(" <@")) {
            return content;
        }
        String trimmed = content.stripLeading();
        if (!trimmed.startsWith("<@")) {
            return content;
        }
        int end = trimmed.indexOf('>');
        if (end < 0 || end + 1 >= trimmed.length()) {
            return content;
        }
        return trimmed.substring(end + 1).stripLeading();
    }

    /**
     * 记录并判断 “消息ID + 场景” 是否已分发。返回 false 表示重复，应当跳过。
     */
    private synchronized boolean markDispatched(String messageId, MessageEventType type) {
        if (messageId == null || messageId.isBlank()) {
            return true;
        }
        String key = messageId + "|" + type;
        if (dispatchedMemo.containsKey(key)) {
            return false;
        }
        if (dispatchedMemo.size() >= MAX_DISPATCH_MEMO) {
            Iterator<String> eldest = dispatchedMemo.keySet().iterator();
            if (eldest.hasNext()) {
                eldest.next();
                eldest.remove();
            }
        }
        dispatchedMemo.put(key, Boolean.TRUE);
        return true;
    }

    private void dispatchC2CEvent(BotEvent event) {
        MessagePayload payload = event.messagePayload();
        if (payload == null) {
            return;
        }
        List<ListenerDefinition> definitions = registry.handlers(MessageEventType.C2C);
        if (definitions.isEmpty()) {
            return;
        }
        // 单聊消息同样可能被重复推送（同一 msg_id），去重避免重复回复、白耗被动回复次数
        if (!markDispatched(payload.getId(), MessageEventType.C2C)) {
            log.debug("同一条单聊消息已分发过，忽略重复推送，消息ID={}", payload.getId());
            return;
        }
        String content = payload.getContent();
        content = content == null ? null : content.strip();
        for (ListenerDefinition definition : definitions) {
            String matched = definition.match(content);
            if (matched == null) {
                continue;
            }
            submit(definition, payload, content, matched, event);
        }
    }

    private void submit(ListenerDefinition definition, MessagePayload payload,
                        String content, String matchedCommand, BotEvent event) {
        if (log.isDebugEnabled()) {
            log.debug("消息事件命中处理器 {}，指令={}，内容={}",
                    definition.describe(), matchedCommand.isEmpty() ? "(全部消息)" : matchedCommand, content);
        }
        try {
            scheduler.schedule(() -> invoke(definition, payload, content, matchedCommand, event));
        } catch (RejectedExecutionException ex) {
            // 队列已满：直接丢弃这条消息的该处理器，避免无限堆积拖垮内存
            log.warn("消息处理队列已满，丢弃本次处理：处理器={}，消息ID={}",
                    definition.describe(), payload.getId());
        }
    }

    private void invoke(ListenerDefinition definition, MessagePayload payload,
                        String content, String matchedCommand, BotEvent event) {
        try {
            Object[] args = buildArgs(definition, payload, content, matchedCommand, event);
            Object result = definition.method().invoke(definition.bean(), args);
            if (result instanceof String reply && !reply.isBlank()) {
                sendReply(payload, reply);
            }
        } catch (InvocationTargetException ex) {
            log.error("消息处理器 {} 执行异常", definition.describe(), ex.getTargetException());
        } catch (Exception ex) {
            log.error("消息处理器 {} 调用失败", definition.describe(), ex);
        }
    }

    private Object[] buildArgs(ListenerDefinition definition, MessagePayload payload,
                              String content, String matchedCommand, BotEvent event) {
        Method method = definition.method();
        Class<?>[] parameterTypes = method.getParameterTypes();
        Object[] args = new Object[parameterTypes.length];
        for (int i = 0; i < parameterTypes.length; i++) {
            Class<?> parameterType = parameterTypes[i];
            if (parameterType.isInstance(payload)) {
                // MessagePayload / Object
                args[i] = payload;
            } else if (BotEvent.class.isAssignableFrom(parameterType)) {
                args[i] = event;
            } else if (QQBotMessageSender.class.isAssignableFrom(parameterType)) {
                args[i] = sender;
            } else if (String.class.equals(parameterType)) {
                // 命中指令之后的参数，未配置指令时为整条消息内容（content 已规范化）
                args[i] = definition.extractArgs(content, matchedCommand);
            } else {
                args[i] = null;
            }
        }
        return args;
    }

    private void sendReply(MessagePayload message, String reply) {
        if (sender == null) {
            log.warn("未配置 QQBotMessageSender，跳过自动回复：{}", reply);
            return;
        }
        // 群聊 / 单聊由 MessagePayload.isGroup() 自动判断
        sender.reply(message, reply);
    }

    /** 容器关闭时释放工作线程，避免线程滞留 */
    @Override
    public void destroy() {
        scheduler.dispose();
    }
}
