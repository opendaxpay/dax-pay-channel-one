package cn.daxpay.open.channel.wechat.code;

/// # 微信回调处理失败类型
///
/// 子应用解析微信回调失败时, 通过 [cn.daxpay.open.channel.wechat.resp.WechatCallbackParseResp#getFailType]
/// 与 [cn.daxpay.open.channel.wechat.resp.WechatTransferCallbackParseResp#getFailType] 回传失败类型,
/// 主应用据此区分验签、凭证、解密等不同失败原因并生成可读文案。
/// 常量值同时作为跨服务传输码, 主应用侧按同值匹配, 两侧必须保持一致。
public final class WechatCallbackFailType {

    /// 通道配置无效(缺少 APIv3 密钥/证书等必填项, 或配置格式非法)
    public static final String CONFIG = "CONFIG";

    /// 验签凭证异常(平台证书下载失败、APIv3 密钥错误或未配置支付公钥)
    public static final String CREDENTIAL = "CREDENTIAL";

    /// 验签失败(签名与平台证书/支付公钥不匹配)
    public static final String SIGN = "SIGN";

    /// 报文格式非法(非微信支付回调报文, 缺少 resource.ciphertext / resource.nonce 等)
    public static final String PARSE = "PARSE";

    /// 验签通过但解密失败(APIv3 密钥不一致)
    public static final String DECRYPT = "DECRYPT";

    private WechatCallbackFailType() {
    }
}
