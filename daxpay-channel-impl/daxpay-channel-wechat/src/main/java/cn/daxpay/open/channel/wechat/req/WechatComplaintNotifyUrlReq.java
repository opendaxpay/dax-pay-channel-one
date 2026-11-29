package cn.daxpay.open.channel.wechat.req;

import cn.daxpay.open.channel.wechat.config.WechatSdkCredential;
import lombok.Data;

/// # 微信投诉通知地址注册请求
///
/// 注册商户投诉回调地址(complaints-v2 notify-url), 微信仅接受 HTTPS 地址;
/// 同一商户号只维护一个地址, 已存在时需先删除再注册。
@Data
public class WechatComplaintNotifyUrlReq {

    /// 通道调用凭证
    private WechatSdkCredential credential;

    /// 投诉通知回调地址(HTTPS)
    private String url;
}
