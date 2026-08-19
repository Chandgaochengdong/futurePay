package com.futurepay.triage.data;

/** 权威数据或队列文件不可用 / 格式非法。属于部署错误，不是业务异常。 */
public class MaterialsException extends RuntimeException {

    public MaterialsException(String message) {
        super(message);
    }

    public MaterialsException(String message, Throwable cause) {
        super(message, cause);
    }
}
