package cn.daxpay.open.channel.wechat.resp;

import lombok.Data;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;

/// # 微信投诉列表查询响应
///
/// 按时间窗拉取的全部分页聚合结果(每条附带协商历史)。
@Data
@Accessors(chain = true)
public class WechatComplaintListResp {

    /// 投诉条目列表
    private List<WechatComplaintItemResp> items = new ArrayList<>();
}
