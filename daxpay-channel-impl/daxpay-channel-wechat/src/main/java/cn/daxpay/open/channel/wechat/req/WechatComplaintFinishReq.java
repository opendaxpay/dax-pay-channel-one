package cn.daxpay.open.channel.wechat.req;

import cn.daxpay.open.channel.wechat.config.WechatSdkCredential;
import lombok.Data;

/// # 微信投诉完结请求
///
/// 调用商户投诉 v2 反馈处理完成接口(complete)。
@Data
public class WechatComplaintFinishReq {

    /// 投诉单号(complaint_id)
    private String complaintId;

    /// 通道调用凭证
    private WechatSdkCredential credential;
}
