package cn.junlaile.msg.stream.relay.multi.support;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/**
 * 提供队列映射缓存统计信息的 REST 端点，
 * 用于监控和调试队列映射管理器的状态。
 * @author junlaile
 */
@Path("/api/queue-mapping")
public class QueueMappingResource {

    private final QueueMappingManager queueMappingManager;

    /**
     * 构造队列映射资源端点。
     *
     * @param queueMappingManager 队列映射管理器实例
     */
    @Inject
    public QueueMappingResource(QueueMappingManager queueMappingManager) {
        this.queueMappingManager = queueMappingManager;
    }

    /**
     * 获取队列映射缓存的统计数据。
     *
     * @return 缓存统计信息对象
     */
    @GET
    @Path("/stats")
    @Produces(MediaType.APPLICATION_JSON)
    public QueueMappingManager.CacheStats getStats() {
        return queueMappingManager.getStats();
    }
}
