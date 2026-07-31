package top.ailisihana.edge.device.core;

import top.ailisihana.edge.device.enums.CommMode;
import top.ailisihana.edge.device.enums.QueueChannel;
import top.ailisihana.edge.device.utils.HexUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

public class DeviceCore {

    /**
     * 通信调度器
     */
    private CommDispatcher commDispatcher;
    /**
     * 写入间隔时间
     */
    private volatile long writeIntervalTime = 50L;
    /**
     * 接收缓冲区
     */
    private final ByteArrayOutputStream receiveBuffer = new ByteArrayOutputStream();
    /**
     * 并发锁
     */
    private final Object bufferLock = new Object();

    /**
     * 获取写入时间间隔
     *
     * @return
     */
    public final long getWriteIntervalTime() {
        return writeIntervalTime;
    }

    /**
     * 设置写入时间间隔(ms)
     *
     * @param writeIntervalTime
     */
    public void setWriteIntervalTime(long writeIntervalTime) {
        this.writeIntervalTime = writeIntervalTime;
    }

    /**
     * 设置通信调度器
     *
     * @param commDispatcher
     */
    public void setCommDispatcher(CommDispatcher commDispatcher) {
        this.commDispatcher = commDispatcher;
    }

    /**
     * 获取通信调度器
     *
     * @return
     */
    public CommDispatcher getCommDispatcher() {
        return this.commDispatcher;
    }

    public final Charset getCharset() {
        return this.commDispatcher.getCharset();
    }

    @FunctionalInterface
    public interface TaskParser<T> {
        /**
         * @param receiveBytes 接收到的字节
         * @param sendBytes    发送的字节
         * @return 解析后的业务结果
         * @throws Exception 业务校验不通过时抛出异常
         */
        T parse(byte[] receiveBytes, byte[] sendBytes) throws Exception;
    }

    interface CommCallbackWrapper extends BiConsumer<byte[], byte[]> {
        void notifyFinalResult(boolean success, Exception lastException);
    }

    /**
     * 打开链接
     *
     * @throws IOException
     */
    public void open() throws IOException {
        this.commDispatcher.open();
    }

    /**
     * 关闭链接
     *
     * @throws IOException
     */
    public void close() throws IOException {
        this.commDispatcher.close();
    }

    /**
     * 发送(基础方法)
     *
     * @param queueChannel
     * @param commMode
     * @param bytes
     * @param priority
     * @param retryCount
     * @param timeout
     * @param dataReceived
     */
    public void send(QueueChannel queueChannel, CommMode commMode, byte[] bytes, int priority, int retryCount, long timeout, BiConsumer<byte[], byte[]> dataReceived) {
        this.commDispatcher.write(queueChannel, commMode, bytes, priority, retryCount, timeout, dataReceived);
    }

    /**
     * 异步发送
     *
     * @param bytes    发送数据
     * @param priority 优先级
     */
    public void sendAsync(byte[] bytes, int priority) {
        this.commDispatcher.write(QueueChannel.NORMAL, CommMode.FIRE_AND_FORGET, bytes, priority, 0, 0, null);
    }


    /**
     * 同步发送(包装成同步)
     *
     * @param bytes      发送数据
     * @param priority   优先级
     * @param retryCount 重试次数
     * @param timeout    单次超时时间
     * @param parser     回调业务解析函数
     * @param <T>
     * @return
     * @throws Exception
     */
    public final <T> T sendSync(byte[] bytes, int priority, int retryCount, long timeout, BiFunction<byte[], byte[], T> parser) throws Exception {
        CompletableFuture<T> future = new CompletableFuture<>();

        // 创建一个复合包装器
        CommCallbackWrapper callbackWrapper = new CommCallbackWrapper() {
            private byte[] lastRead;
            private byte[] lastWrite;

            @Override
            public void accept(byte[] readBytes, byte[] writeBytes) {
                this.lastRead = readBytes;
                this.lastWrite = writeBytes;

                // 执行业务解析
                T result = parser.apply(readBytes, writeBytes);

                // 如果业务层返回 null（表示数据非法需要重试），主动抛出异常驱动重试
                if (result == null) {
                    throw new RuntimeException("业务处理校验结果返回 null");
                }

                // 如果解析成功且无异常，立刻使 Future 完结！让主线程无需等待，直接返回
                future.complete(result);
            }

            @Override
            public void notifyFinalResult(boolean success, Exception lastException) {
                // 当所有的重试轮次全部结束（或者彻底失败）时，CommDispatcher 会调用这个方法
                if (!success) {
                    // 如果彻底失败了，把最后一次记录的异常注入到 future 中，唤醒主线程
                    future.completeExceptionally(lastException != null ? lastException : new RuntimeException("未知通信错误"));
                } else {
                    // 安全兜底：确保 future 判定成功
                    if (!future.isDone()) {
                        try {
                            T result = parser.apply(lastRead, lastWrite);
                            future.complete(result);
                        } catch (Exception e) {
                            future.completeExceptionally(e);
                        }
                    }
                }
            }
        };

        // 依然调用底层的 write 压入队列
        this.send(QueueChannel.PRIORITY, CommMode.WAIT_RESPONSE, bytes, priority, retryCount, timeout, callbackWrapper);

        try {
            return future.get();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause; // 抛出最后一次的真实异常给调用者
            }
            throw e;
        }
    }

    /**
     * 收到原始数据时
     *
     * @param rawBytes
     */
    public final void onRawDataReceived(byte[] rawBytes) {

        List<byte[]> completeFrames;

        synchronized (bufferLock) {
            // 灌入缓冲区
            try {
                receiveBuffer.write(rawBytes);
            } catch (IOException ignored) {
            }

            // 调用可复写的解析方法，提取出所有的完整帧
            completeFrames = splitFrames(receiveBuffer);
        }

        // 跨出锁区，把解析出来的完整帧逐个抛给调度层认领
        if (this.commDispatcher != null && !completeFrames.isEmpty()) {
            for (byte[] frame : completeFrames) {
                this.commDispatcher.handleCompleteFrame(frame);
            }
        }
    }

    /**
     * 从缓冲区中拆分出完整的协议帧。
     * <p>
     * 默认实现为简单处理：将当前缓冲区内的所有数据整体作为一个数据帧提取，并清空缓冲区。
     * 子类可重写此方法以实现具体的粘包、断包和拆包逻辑（如基于固定长度、特殊帧尾或长度域）。
     * </p>
     *
     * @param buffer 待拆分的字节缓冲区
     * @return 拆分出的数据帧列表，若缓冲区无数据则返回空列表
     */
    protected List<byte[]> splitFrames(ByteArrayOutputStream buffer) {
        List<byte[]> frames = new ArrayList<>();
        if (buffer.size() == 0) return frames;

        // 默认行为：将当前缓存区全部字节抠出来当作一帧
        byte[] frame = buffer.toByteArray();
        frames.add(frame);

        // 清空缓冲区
        buffer.reset();
        return frames;
    }

    public final void clearReceiveBuffer() {
        synchronized (bufferLock) {
            receiveBuffer.reset();
        }
    }


    /**
     * 基础校验
     * 验证这串数据是不是一个合法的
     *
     * @param receiveBytes
     * @return
     */
    protected boolean validate(byte[] receiveBytes) {
        if (receiveBytes == null || receiveBytes.length < 1) {
            return false;
        }
        return true;
    }

    /**
     * 强校验
     * 如果是多设备共享通信调度层，必须重写该方法，通过(拨码器地址)等设备唯一ID进行匹配
     *
     * @param sendBytes    发送
     * @param receiveBytes 当前接收
     * @return
     */
    protected boolean isMatch(byte[] sendBytes, byte[] receiveBytes) {
        if (receiveBytes == null || receiveBytes.length < 1) return false;
        return validate(receiveBytes);
    }

    /**
     * 接收到设备主动上报数据时
     * 如果是多设备共享通信调度层，必须重写该方法，通过(拨码器地址)等设备唯一ID进行匹配
     *
     * @param receiveBytes 接收到的设备完整协议帧数据
     */
    public void onDeviceReported(byte[] receiveBytes) {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
        String now = LocalDateTime.now().format(formatter);

        System.out.println(now + " 被标记为主动上报的帧:" + HexUtils.bytesToHexString(receiveBytes));
    }

    /**
     * 可作为默认回调
     *
     * @param receiveBytes
     * @param sendBytes
     */
    protected void callback(byte[] receiveBytes, byte[] sendBytes) {
        System.out.println("进入默认回调:");
        System.out.println("发送:" + HexUtils.bytesToHexString(sendBytes));
        System.out.println("接收:" + HexUtils.bytesToHexString(receiveBytes));
    }

    /**
     * 队列执行完毕后执行
     */
    public void onAllTasksCompleted() {
        // System.out.println("当前所有队列执行完毕");
    }
}
