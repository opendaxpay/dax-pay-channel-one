package cn.daxpay.open.channel.wechat.resp;

import lombok.Data;
import lombok.experimental.Accessors;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/// # 微信投诉协商记录响应
///
/// 协商历史(negotiation-historys)单条留言, 商家回复与用户留言按 operateType 映射方向。
@Data
@Accessors(chain = true)
public class WechatComplaintNegoItemResp {

    /// 渠道协商记录ID(log_id)
    private String channelNegoId;

    /// 协商方向: user/merchant
    private String direction;

    /// 留言内容(operate_details, 可空)
    private String content;

    /// 图片资源 URL 列表(可空)
    private List<String> imageUrls = new ArrayList<>();

    /// 协商发生时间(operate_time, 带时区偏移, 可空)
    private OffsetDateTime negoTime;
}
