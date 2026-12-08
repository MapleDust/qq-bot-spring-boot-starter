package top.fcidd.qqbot.starter.event;

import lombok.extern.log4j.Log4j2;
import org.springframework.context.ApplicationEventPublisher;
import top.fcidd.qqbot.starter.dispatch.MessageEventDispatcher;

/**
 * 网关原始事件入口：打日志 → 分发给注解监听器 → 发布 Spring 事件。
 * <p>
 * 三个环节互相隔离，任一环节抛异常都不会打断网关的接收流。
 */
@Log4j2
public class EventHandler {
    private final ApplicationEventPublisher publisher;
    private final MessageEventLogger messageEventLogger;
    private final MessageEventDispatcher messageEventDispatcher;

    public EventHandler(ApplicationEventPublisher publisher) {
        this(publisher, new MessageEventLogger(), null);
    }

    public EventHandler(ApplicationEventPublisher publisher, MessageEventLogger messageEventLogger) {
        this(publisher, messageEventLogger, null);
    }

    public EventHandler(ApplicationEventPublisher publisher,
                        MessageEventLogger messageEventLogger,
                        MessageEventDispatcher messageEventDispatcher) {
        this.publisher = publisher;
        this.messageEventLogger = messageEventLogger;
        this.messageEventDispatcher = messageEventDispatcher;
    }

    public void onRawEvent(BotEvent event) {
        if (event == null) {
            return;
        }
        boolean dispatch = event.getOp() != null && event.getOp() == 0;
        // 已知的消息事件由 MessageEventLogger 打明细，这里不重复记 info（否则每条消息两条日志）；
        // 只有“未预期”的 Dispatch 事件才打 info，方便发现平台新增事件；控制帧一律 debug
        if (dispatch && event.getT() != null && !MessageEventLogger.supports(event.getT())) {
            log.info("收到网关事件 op=0, t={}, s={}", event.getT(), event.getS());
        } else if (log.isDebugEnabled()) {
            log.debug("收到网关事件 op={}, t={}, s={}", event.getOp(), event.getT(), event.getS());
        }

        // 消息明细日志（内部自带级别短路，INFO 关闭时不会做消息体解析）
        try {
            if (messageEventLogger != null) {
                messageEventLogger.handle(event);
            }
        } catch (Exception ex) {
            log.error("消息事件日志打印失败，t={}", event.getT(), ex);
        }
        try {
            if (messageEventDispatcher != null) {
                messageEventDispatcher.dispatch(event);
            }
        } catch (Exception ex) {
            log.error("消息事件分发失败，t={}", event.getT(), ex);
        }
        // 心跳帧 / Hello 没有业务含义，发布给 Spring 监听器只是徒增开销，直接跳过
        if (!dispatch) {
            return;
        }
        try {
            publisher.publishEvent(event);
        } catch (Exception ex) {
            log.error("发布 BotEvent 失败，t={}", event.getT(), ex);
        }
    }
}
