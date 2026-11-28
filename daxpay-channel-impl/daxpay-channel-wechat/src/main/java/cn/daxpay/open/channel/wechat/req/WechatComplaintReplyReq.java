package cn.daxpay.open.channel.wechat.req;

import cn.daxpay.open.channel.wechat.config.WechatSdkCredential;
import lombok.Data;

import java.util.List;

/// # 微信投诉留言回复请求
///
/// 调用商户投诉 v2 回复接口(submitResponse), responseImages 为经图片上传取得的 media_id 列表。
/// 通道约束: 回复内容不超过 500 字, 回复图片不超过 4 张。
@Data
public class WechatComplaintReplyReq {

    /// 投诉单号(complaint_id)
    private String complaintId;

    /// 回复内容(不超过 500 字)
    private String content;

    /// 回复图片 media_id 列表(可空, 不超过 4 张)
    private List<String> imageMediaIds;

    /// 通道调用凭证
    private WechatSdkCredential credential;
}
