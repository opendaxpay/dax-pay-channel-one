package cn.daxpay.open.channel.wechat.resp;

import lombok.Data;
import lombok.experimental.Accessors;

/// # 微信投诉回调验签解析响应(与主应用镜像)
///
/// 仅承载投诉回调([cn.daxpay.open.channel.wechat.service.callback.WechatCallbackParseService#parseComplaint])
/// 的验签结果与解密后的投诉线索, 与支付/退款、转账回调响应解耦。
@Data
@Accessors(chain = true)
public class WechatComplaintCallbackParseResp {

    /// 验签是否通过
    private boolean verified;

    /// 失败类型(见 [cn.daxpay.open.channel.wechat.code.WechatCallbackFailType], 验签通过时为空)
    private String failType;

    /// 失败原因(验签通过时为空)
    private String failMsg;

    /// 回调通知ID(明文 body 顶层 id, 验签前即可提取)
    private String notifyId;

    /// 回调事件类型(明文 body 顶层 event_type, 验签前即可提取)
    private String eventType;

    /// 微信投诉单号(解密后: complaint_id)
    private String complaintId;

    /// 投诉动作类型(解密后: action_type)
    private String actionType;
}
