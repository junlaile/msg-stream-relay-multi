package cn.junlaile.msg.stream.relay.multi.support;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * 提供轻量级消息格式化与预览能力，适用于日志热点路径。
 * @author junlaile
 */
@ApplicationScoped
public class MessageFormatter {

    public String preview(String content, int maxLength) {
        if (content == null || content.length() <= maxLength) {
            return content;
        }
        if (maxLength <= 3) {
            return content.substring(0, Math.max(0, maxLength));
        }
        return content.substring(0, maxLength - 3) + "...";
    }
}


