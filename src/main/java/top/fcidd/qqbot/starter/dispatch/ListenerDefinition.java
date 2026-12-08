package top.fcidd.qqbot.starter.dispatch;

import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 一个被注解声明的消息处理方法的描述。
 * <p>
 * {@code commands} 支持一个方法挂多个指令，命中任意一个即触发；{@code commands} 为空表示匹配该场景下的全部消息。
 * 指令在注册时已去首尾空白，配合 {@link #match(String)} 使用可以做到“每条消息只 trim 一次”。
 */
public record ListenerDefinition(Object bean,
                                 Method method,
                                 MessageEventType type,
                                 List<String> commands,
                                 boolean ignoreCase) {

    /**
     * 判断消息内容命中哪个指令。
     *
     * @param trimmedContent 已去首尾空白的内容
     * @return 命中的指令（未配置指令时为 {@code ""}）；不命中返回 {@code null}
     */
    public String match(String trimmedContent) {
        if (commands.isEmpty()) {
            return "";
        }
        for (String command : commands) {
            if (CommandMatcher.matchesTrimmed(trimmedContent, command, ignoreCase)) {
                return command;
            }
        }
        return null;
    }

    /** 是否命中（不关心命中的是哪个指令时使用） */
    public boolean matches(String trimmedContent) {
        return match(trimmedContent) != null;
    }

    /**
     * 取出命中指令之后的参数；未配置指令时返回整条消息内容。
     *
     * @param trimmedContent 已去首尾空白的内容
     * @param matchedCommand {@link #match(String)} 的返回值
     */
    public String extractArgs(String trimmedContent, String matchedCommand) {
        if (trimmedContent == null) {
            return "";
        }
        if (matchedCommand == null || matchedCommand.isEmpty()) {
            return trimmedContent;
        }
        return CommandMatcher.extractArgsTrimmed(trimmedContent, matchedCommand, ignoreCase);
    }

    /** 便于日志展示的指令描述 */
    public String commandLabel() {
        return commands.isEmpty() ? "(全部消息)" : String.join(" / ", commands);
    }

    public String describe() {
        return ClassUtils.getUserClass(bean).getSimpleName() + "#" + method.getName();
    }
}
