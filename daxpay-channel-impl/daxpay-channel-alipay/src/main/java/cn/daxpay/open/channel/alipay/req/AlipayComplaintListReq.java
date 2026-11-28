package cn.daxpay.open.channel.alipay.req;

import cn.daxpay.open.channel.alipay.config.AlipaySdkCredential;
import lombok.Data;

import java.time.OffsetDateTime;

/// # 支付宝投诉列表查询请求
///
/// 主应用轮询/手动同步时转发, 按 [startTime, endTime] 投诉时间窗拉取全部分页。
@Data
public class AlipayComplaintListReq {

    /// 同步时间窗起点(带时区偏移, 上送参数按东八区格式化, 含)
    private OffsetDateTime startTime;

    /// 同步时间窗终点(带时区偏移, 上送参数按东八区格式化, 含)
    private OffsetDateTime endTime;

    /// 通道调用凭证
    private AlipaySdkCredential credential;
}
