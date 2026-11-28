package cn.daxpay.open.channel.alipay.resp;

import lombok.Data;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.List;

/// # 支付宝投诉列表查询响应
///
/// 按时间窗拉取的全部分页聚合结果。
@Data
@Accessors(chain = true)
public class AlipayComplaintListResp {

    /// 投诉条目列表
    private List<AlipayComplaintItemResp> items = new ArrayList<>();
}
