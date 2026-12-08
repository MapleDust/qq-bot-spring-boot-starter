package top.fcidd.qqbot.starter.event;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import lombok.extern.log4j.Log4j2;
import top.fcidd.qqbot.starter.model.message.MessagePayload;
import top.fcidd.qqbot.starter.util.JsonUtils;

/**
 * 网关下发的原始事件。
 * <p>
 * {@code d} 是未定型的 Object（通常是 Map）。消息类事件需要强类型视图时请调用
 * {@link #messagePayload()}：它会在首次调用时转换一次并缓存，日志打印与注解分发共用同一实例，
 * 避免同一条消息被重复做「Map → 对象」的整树转换（这是以前每帧 3 次转换、CPU 与垃圾峰值偏高的根因）。
 */
@Log4j2
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class BotEvent {
    /** 事件 ID，平台下发的唯一标识（消息类事件的真实 ID 在 d.id，由 MessagePayload 承载） */
    private String id;
    private Integer op;
    private String t;
    private Long s;
    private Object d;

    /** 类型化消息体缓存，避免重复转换；解析失败同样缓存，防止每帧重试 */
    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private transient volatile MessagePayload messagePayload;

    @JsonIgnore
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private transient volatile boolean messagePayloadResolved;

    @JsonProperty("id")
    public String getId() {
        return id;
    }

    @JsonProperty("op")
    public Integer getOp() {
        return op;
    }

    @JsonProperty("t")
    public String getT() {
        return t;
    }

    @JsonProperty("s")
    public Long getS() {
        return s;
    }

    @JsonProperty("d")
    public Object getD() {
        return d;
    }

    /**
     * 获取类型化的消息体，首次调用时转换并缓存；不是消息事件或解析失败时返回 {@code null}。
     */
    public MessagePayload messagePayload() {
        if (messagePayloadResolved) {
            return messagePayload;
        }
        synchronized (this) {
            if (messagePayloadResolved) {
                return messagePayload;
            }
            MessagePayload parsed = null;
            Object data = this.d;
            if (data != null) {
                try {
                    parsed = JsonUtils.convert(data, MessagePayload.class);
                } catch (IllegalArgumentException ex) {
                    log.warn("解析消息体失败，t={}，原始内容={}", t, data, ex);
                }
            }
            this.messagePayload = parsed;
            this.messagePayloadResolved = true;
            return parsed;
        }
    }
}
