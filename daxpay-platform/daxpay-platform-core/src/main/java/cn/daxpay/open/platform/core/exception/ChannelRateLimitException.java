package cn.daxpay.open.platform.core.exception;

/// # 通道限流异常
///
/// 第三方通道返回限流(如微信 429 / FREQUENCY_LIMIT_EXCEED / 频率过快)时抛出。
/// 使用独立错误码 [ChannelErrorCode#RATE_LIMITED] 与消息 key channel.error.rateLimitedWithDetail,
/// 便于主应用识别后执行冷却与指数退避, 不与普通 SDK 调用失败混淆。
public class ChannelRateLimitException extends ChannelServiceException {

    public ChannelRateLimitException(String detail) {
        super(ChannelErrorCode.RATE_LIMITED.getCode(), "channel.error.rateLimitedWithDetail", detail);
    }

    public ChannelRateLimitException(String detail, Throwable cause) {
        super(ChannelErrorCode.RATE_LIMITED.getCode(), "channel.error.rateLimitedWithDetail",
                detail + " - " + cause.getMessage());
        initCause(cause);
    }
}
