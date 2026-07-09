### 边缘设备核心（Edge Device Core）

> 一个基于 Java 的极致轻量工业设备通信框架，用于构建工业物联网（IIoT）边缘网关。

![Java](https://img.shields.io/badge/Java-17-orange)
![Protocol](https://img.shields.io/badge/Protocol-TCP%20Client%20%7C%20TCP%20Server%20%7C%20UDP%20%7C%20Serial-blue)
![IIoT](https://img.shields.io/badge/Industry-IIoT-green)


#### 项目简介

**Edge Device Core** 是一个面向工业现场的设备通信基础框架。

针对工业设备接入过程中常见的问题：

- 厂家协议不统一
- 私有数据帧复杂
- 通信方式多样
- 请求响应难管理
- 设备状态难维护

提供统一的通信抽象、协议解析、设备管理以及指令调度能力。

帮助开发者快速构建：

- 工业物联网网关
- 智能设备控制系统
- 数据采集平台
- 自动化控制终端


---

### 核心能力

#### 1. 统一通信抽象

支持工业现场常见通信方式：

| 通信方式   | 支持 |
| ---------- | ---- |
| TCP Client | ✅    |
| TCP Server | ✅    |
| UDP        | ✅    |
| RS232      | ✅    |
| RS485      | ✅    |

通过统一通信模型：

- 业务层
- 设备驱动层
- 通信抽象层
- TCP / UDP / Serial

上层业务无需关注底层通信细节。

同一套设备驱动逻辑，可以自由切换不同通信链路。

#### 2. 高扩展协议适配能力

支持各种厂家私有协议。

通过设备驱动扩展机制，无需修改框架核心代码， 只需继承 DeviceCore 实现具体设备逻辑，即可快速完成设备接入


支持：

- 自定义帧头
- 自定义帧长度
- 自定义数据结构
- 自定义校验算法
- 请求/响应匹配
- 主动数据上报



### 设计目标

Edge Device Core 不是简单的通信工具，而是一个：

> 面向工业现场的设备接入基础设施。

目标：

- 降低设备接入成本
- 屏蔽复杂通信细节
- 提升设备系统稳定性
- 加快工业应用开发



### 技术特点

| 能力         | 支持 |
| ------------ | ---- |
| TCP通信      | ✅    |
| UDP通信      | ✅    |
| 串口通信     | ✅    |
| 私有协议     | ✅    |
| Modbus扩展   | ✅    |
| 请求响应匹配 | ✅    |
| FIFO调度     | ✅    |
| 多设备管理   | ✅    |
| 边缘网关部署 | ✅    |





### Maven坐标

```
<dependency>
	<groupId>top.ailisihana</groupId>
	<artifactId>edge-device-core</artifactId>
	<version>0.9.0-beta.1</version>
</dependency>
```



### 使用示例

ailisihana将以一个除湿机设备的接入来讲述使用方式

1.创建除湿机设备异常代码表枚举

```
package com.alice;

import lombok.Getter;

/**
 * 异常代码表 (Exception Code)
 */
@Getter
public enum DehumidifierExceptionCode {

    ILLEGAL_FC(1, "ILLEGAL_FC", "无效功能码"),
    ILLEGAL_REG(2, "ILLEGAL_REG", "无效寄存器"),
    ILLEGAL_DATA(3, "ILLEGAL_DATA", "无效数据，数据范围超限"),
    DEVICE_FAILURE(4, "DEVICEFAILURE", "设备操作数据失败"),
    ACKNOWLEDGE(5, "ACKNOWLEDGE", "操作进行中，没有结束"),
    DEVICE_BUSY(6, "DEVICE BUSY", "设备忙，无法操作");

    private final int code;
    private final String name;
    private final String description;
    
    DehumidifierExceptionCode(int code, String name, String description) {
        this.code = code;
        this.name = name;
        this.description = description;
    }

    /**
     * 根据 code 查找对应的异常枚举
     */
    public static DehumidifierExceptionCode getByCode(int code) {
        for (DehumidifierExceptionCode ec : DehumidifierExceptionCode.values()) {
            if (ec.getCode() == code) {
                return ec;
            }
        }
        return null;
    }
}
```

2.创建分子筛设备响应参数结构

```
package com.alice;

import lombok.Data;

/**
 * 参数结构
 */
@Data
public class Environment {
    /**
     * 内部温度
     */
    private double internalTemperature;
    /**
     * 外部温度
     */
    private double externalTemperature;
    /**
     * 湿度
     */
    private double humidity;

    @Override
    public String toString() {
        return "EnvironmentU14{" +
                "内部温度=" + internalTemperature + "℃" +
                ", 外部温度=" + externalTemperature + "℃" +
                ", 湿度=" + humidity + "%" +
                '}';
    }
}

```

3.派生分子筛设备实体：通过继承框架基类 `DeviceCore`，重写相关核心生命周期与数据拦截接口，完成设备层的定制化开发

```
package com.alice;

import lombok.Data;
import top.ailisihana.edge.device.core.DeviceCore;
import top.ailisihana.edge.device.utils.ByteUtils;
import top.ailisihana.edge.device.utils.CheckSumUtils;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * 派生分子筛设备实体
 */
@Data
public class DehumidifierDevice extends DeviceCore {

    /**
     * 设备地址(10进制)
     */
    private int address;

    /**
     * 读运行参数功能码
     */
    private final byte READ_RUN_PARAM = 0x03;
    /**
     * 配置运行参数功能码
     */
    private final byte CONFIG_RUN_PARM = 0x10;

    /**
     * 查询温湿度
     *
     * @return
     * @throws Exception
     */
    public Environment queryEnvironment() throws Exception {
        byte[] dataDomain = new byte[]{
                (byte) 0x00,
                (byte) 0x0A,
                (byte) 0x00,
                (byte) 0x03
        };
        byte[] completeFrame = this.buildFullFrame(this.READ_RUN_PARAM, dataDomain);

        return super.writeSync(
                completeFrame,
                0,
                500L,
                (receive, write) -> parseEnvironment(receive, write)
        );
    }

    /**
     * 解析发送查询温湿度协议帧后的接收帧
     *
     * @param receive
     * @param write
     * @return
     */
    private Environment parseEnvironment(byte[] receive, byte[] write) {
        // 异常码处理
        this.handleExceptionCode(receive, write);

        if ((receive[2] & 0xFF) != 6) {
            throw new IllegalArgumentException("返回数据长度异常：" + (receive[2] & 0xFF));
        }

        if (receive.length < 11) {
            throw new IllegalArgumentException("返回数据长度不足：" + receive.length);
        }

        Environment environment = new Environment();

        double internalTemperature = ByteUtils.readUInt16(receive, 3) / 10.0 - 25;
        double externalTemperature = ByteUtils.readUInt16(receive, 5) / 10.0 - 25;
        double humidity = ByteUtils.readUInt16(receive, 7) / 10.0;

        environment.setInternalTemperature(internalTemperature);
        environment.setExternalTemperature(externalTemperature);
        environment.setHumidity(humidity);

        return environment;
    }

    /**
     * 构建完整协议帧
     *
     * @param functionCode 功能码
     * @param data         数据
     * @return
     */
    private byte[] buildFullFrame(byte functionCode, byte[] data) {
        // 定义总长度：地址(1) + 功能码(1) + 数据长度 + CRC(2)
        int dataLen = (data != null) ? data.length : 0;
        byte[] fullFrame = new byte[2 + dataLen + 2];

        // 组装头部
        fullFrame[0] = (byte) (address & 0xFF);
        fullFrame[1] = functionCode;

        // 组装数据区
        if (dataLen > 0) {
            System.arraycopy(data, 0, fullFrame, 2, dataLen);
        }

        // 计算 CRC 校验码
        byte[] tmpFrame = new byte[2 + dataLen];
        System.arraycopy(fullFrame, 0, tmpFrame, 0, tmpFrame.length);
        byte[] modbusCRC16 = CheckSumUtils.getModbusCRC16(tmpFrame);

        // 组装 CRC
        System.arraycopy(modbusCRC16, 0, fullFrame, 2 + dataLen, 2);

        return fullFrame;
    }

    /**
     * 强校验匹配
     * 如果是多设备共享通信调度层，必须重写该方法，通过(拨码器地址)等设备唯一ID进行匹配
     *
     * @param writeBytes 写入
     * @param readBytes  读取
     * @return
     */
    @Override
    protected final boolean isMatch(byte[] writeBytes, byte[] readBytes) {
        // 判断接收到的帧是否属于该设备
        if (readBytes[0] != (byte) (address & 0xFF)) {
            return false;
        }
        // 判断接收到的帧是否是写入的帧的响应
        if (writeBytes[0] != readBytes[0]) {
            return false;
        }
        if ((writeBytes[1] != readBytes[1]) && (((writeBytes[1] & 0xFF) | 0x80) != (readBytes[1] & 0xFF))) {
            return false;
        }
        return super.isMatch(writeBytes, readBytes);
    }

    /**
     * 处理接收到的协议帧中的异常码
     *
     * @param receive 接收帧
     * @param write   写入帧
     * @return
     */
    private void handleExceptionCode(byte[] receive, byte[] write) {
        if (((write[1] & 0xFF) | 0x80) == (receive[1] & 0xFF)) {
            int exceptionCode = receive[2];
            throw new RuntimeException(DehumidifierExceptionCode.getByCode(exceptionCode).getDescription());
        }
    }

    /**
     * 从缓冲区中拆分出完整的协议帧。
     * <p>
     * 默认实现为简单处理：将当前缓冲区内的所有数据整体作为一个数据帧提取，并清空缓冲区。
     * 重写此方法以实现具体的粘包、断包和拆包逻辑（如基于固定长度、特殊帧尾或长度域）。
     * </p>
     *
     * @param buffer 待拆分的字节缓冲区
     * @return 拆分出的数据帧列表，若缓冲区无数据则返回空列表
     */
    @Override
    protected List<byte[]> splitFrames(ByteArrayOutputStream buffer) {
        return super.splitFrames(buffer);
    }

    /**
     * 基础校验
     * 验证这串数据是不是一个合法的
     *
     * @param readBytes
     * @return
     */
    @Override
    protected boolean validate(byte[] readBytes) {
        return super.validate(readBytes);
    }

    /**
     * 接收到设备主动上报数据时
     * 如果是多设备共享通信调度层，必须重写该方法，通过设备唯一ID进行匹配
     *
     * @param readBytes 读取到的设备完整协议帧数据
     */
    @Override
    public void onDeviceReported(byte[] readBytes) {
        super.onDeviceReported(readBytes);
    }

    /**
     * 通信调度器队列执行完毕后执行
     */
    @Override
    public void onAllTasksCompleted() {
        super.onAllTasksCompleted();
    }
}

```

4.业务层可以直接使用并管理设备的生命周期，此次简单使用

```
package com.alice;


import top.ailisihana.edge.device.core.CommDispatcher;
import top.ailisihana.edge.device.core.CommDispatcherManager;

public class Main {
    public static void main(String[] args) throws Exception {
        // 获取通信链路(通信调度器)
        CommDispatcher dispatcher = CommDispatcherManager.create("tcp", "192.168.1.113:8234");
        // 创建具体设备对象
        DehumidifierDevice device = new DehumidifierDevice();
        device.setAddress(1);
        // 设备和通信链路双向绑定
        // 一个设备只能绑定在同一个通信链路上，但一个通信链路上可以挂载多个设备
        device.setCommDispatcher(dispatcher);
        dispatcher.addDevice(device);
        Environment environment = device.queryEnvironment();
        System.out.println(environment.toString());

    }
}
```

5.执行完后Console打印

```
[commDispatcher-pool-1] [首次写入] TaskID: 1449293084 数据: 01 03 00 0A 00 03 25 C9
[收到设备原始数据 | 当前缓冲区全量数据]：01 03 06 03 00 00 00 00 00 21 46
EnvironmentU14{内部温度=51.8℃, 外部温度=-25.0℃, 湿度=0.0%}
```

