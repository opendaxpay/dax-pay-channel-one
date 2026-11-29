package cn.daxpay.open.channel.alipay.req;

import cn.daxpay.open.channel.alipay.config.AlipaySdkCredential;
import lombok.Data;
import lombok.experimental.Accessors;

/// # 支付宝投诉单笔查询请求
///
/// 按投诉工单ID回查单笔投诉详情(`alipay.security.risk.complaint.info.query`),
/// 供主应用投诉回调与未完结单刷新使用。
@Data
@Accessors(chain = true)
public class AlipayComplaintDetailReq {

    /// 投诉工单ID(支付宝投诉主键 id, 即列表同步回传的 channelComplaintId)
    private String complaintId;

    /// 通道调用凭证
    private AlipaySdkCredential credential;
}
