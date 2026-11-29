package cn.daxpay.open.channel.wechat.req;

import cn.daxpay.open.channel.wechat.config.WechatSdkCredential;
import lombok.Data;

/// # 微信投诉通知地址查询/删除请求
///
/// 查询与删除按商户号维度操作, 仅需通道凭证。
@Data
public class WechatComplaintNotifyUrlQueryReq {

    /// 通道调用凭证
    private WechatSdkCredential credential;
}
