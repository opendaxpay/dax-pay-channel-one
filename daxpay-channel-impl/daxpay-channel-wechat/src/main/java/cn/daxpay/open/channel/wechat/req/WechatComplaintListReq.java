package cn.daxpay.open.channel.wechat.req;

import cn.daxpay.open.channel.wechat.config.WechatSdkCredential;
import lombok.Data;

import java.time.OffsetDateTime;

/// # 微信投诉列表查询请求
///
/// 主应用轮询/手动同步时转发, 按 [startTime, endTime] 投诉时间窗拉取全部分页,
/// 是否逐单附带协商历史由 [withNegos] 控制(轮询场景可关闭以降低调用量)。
@Data
public class WechatComplaintListReq {

    /// 同步时间窗起点(带时区偏移, 查询日期按东八区折算, 含)
    private OffsetDateTime startTime;

    /// 同步时间窗终点(带时区偏移, 查询日期按东八区折算, 含)
    private OffsetDateTime endTime;

    /// 是否逐单拉取协商历史(默认 true, 兼容手动同步; 定时轮询传 false 降低调用量)
    private Boolean withNegos = true;

    /// 通道调用凭证
    private WechatSdkCredential credential;
}
