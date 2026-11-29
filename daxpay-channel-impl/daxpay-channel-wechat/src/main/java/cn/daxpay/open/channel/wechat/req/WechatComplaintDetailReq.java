package cn.daxpay.open.channel.wechat.req;

import cn.daxpay.open.channel.wechat.config.WechatSdkCredential;
import lombok.Data;
import lombok.experimental.Accessors;

/// # 微信投诉单详情查询请求
///
/// 主应用按通道投诉单号回查单笔投诉时转发, 调用商户投诉 v2(complaints-v2)查询投诉单详情接口,
/// 并附带协商历史增量。
@Data
@Accessors(chain = true)
public class WechatComplaintDetailReq {

    /// 通道调用凭证
    private WechatSdkCredential credential;

    /// 投诉单号(complaint_id)
    private String complaintId;
}
