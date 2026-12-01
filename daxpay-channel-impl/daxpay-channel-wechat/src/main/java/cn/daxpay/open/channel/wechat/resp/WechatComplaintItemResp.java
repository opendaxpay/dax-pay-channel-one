package cn.daxpay.open.channel.wechat.resp;

import lombok.Data;
import lombok.experimental.Accessors;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/// # 微信投诉条目响应
///
/// 商户投诉 v2(complaints-v2)单条投诉的标准化结果, 含协商历史增量,
/// 字段语义与主应用投诉域 ComplaintSyncBo 对齐。
@Data
@Accessors(chain = true)
public class WechatComplaintItemResp {

    /// 投诉单号(complaint_id)
    private String channelComplaintId;

    /// 被诉商户号(complained_mchid)
    private String complainedMchid;

    /// 商户订单号(投诉关联交易 out_trade_no, 取首条, 可空)
    private String outTradeNo;

    /// 微信支付订单号(transaction_id, 取首条, 可空)
    private String outOrderNo;

    /// 投诉涉及金额(分, 申请退款金额优先, 未申请退款时取关联订单金额, 可空)
    private Long amount;

    /// 投诉类型(problem_type, 可空)
    private String complaintType;

    /// 投诉原因摘要(problem_description 截断, 可空)
    private String complaintReason;

    /// 投诉内容全文(complaint_detail, 可空)
    private String complaintContent;

    /// 投诉人联系方式(payer_phone, 可空)
    private String payerContact;

    /// 统一状态: pending/processing/finished
    private String status;

    /// 微信原始状态(complaint_state, 可空)
    private String channelStatus;

    /// 投诉发生时间(带时区偏移, 可空)
    private OffsetDateTime complaintTime;

    /// 用户投诉图片 URL 列表(临时资源, 查看时代理拉取, 可空)
    private List<String> imageUrls = new ArrayList<>();

    /// 协商历史增量(时间窗内全部, 可空)
    private List<WechatComplaintNegoItemResp> negos = new ArrayList<>();
}
