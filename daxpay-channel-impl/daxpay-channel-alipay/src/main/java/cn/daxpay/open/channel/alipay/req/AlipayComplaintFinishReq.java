package cn.daxpay.open.channel.alipay.req;

import cn.daxpay.open.channel.alipay.config.AlipaySdkCredential;
import lombok.Data;

/// # 支付宝投诉完结请求
///
/// 调用 `alipay.security.risk.complaint.process.finish` 反馈处理完成。
@Data
public class AlipayComplaintFinishReq {

    /// 投诉工单ID(支付宝投诉主键)
    private String complaintId;

    /// 商家处理结果码(如 REFUND_SUCCESS 等, 见支付宝文档; 为空时回落 REFUND_SUCCESS)
    private String processCode;

    /// 处理备注(可空)
    private String remark;

    /// 通道调用凭证
    private AlipaySdkCredential credential;
}
