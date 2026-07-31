package top.ailisihana.edge.device.enums;

/**
 * 命令入队通道类型
 */
public enum QueueChannel {
    /**
     * 优先通道（投递至 PriorityBlockingQueue，可按 task.priority 插队，调度器优先消费）
     */
    PRIORITY,

    /**
     * 普通通道（投递至 ConcurrentLinkedQueue，严格按 FIFO 顺序排队）
     */
    NORMAL
}
