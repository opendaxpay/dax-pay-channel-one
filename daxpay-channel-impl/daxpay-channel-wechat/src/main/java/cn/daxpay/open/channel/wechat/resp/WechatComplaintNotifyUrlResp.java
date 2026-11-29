package cn.daxpay.open.channel.wechat.resp;

import lombok.Data;
import lombok.experimental.Accessors;

/// # 微信投诉通知地址响应
///
/// 承载微信返回的投诉通知地址配置(商户号 + 回调地址)。
@Data
@Accessors(chain = true)
public class WechatComplaintNotifyUrlResp {

    /// 商户号
    private String mchid;

    /// 投诉通知回调地址
    private String url;
}
