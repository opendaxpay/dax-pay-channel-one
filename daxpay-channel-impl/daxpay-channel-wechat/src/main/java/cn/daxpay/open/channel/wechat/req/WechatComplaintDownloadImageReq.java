package cn.daxpay.open.channel.wechat.req;

import cn.daxpay.open.channel.wechat.config.WechatSdkCredential;
import lombok.Data;

/// # 微信投诉图片下载请求
///
/// 用户投诉图片为临时资源(详情返回的 mediaUrl), 经子应用代为拉取字节回传。
@Data
public class WechatComplaintDownloadImageReq {

    /// 图片资源 URL(投诉详情 mediaUrl 原值)
    private String mediaUrl;

    /// 通道调用凭证
    private WechatSdkCredential credential;
}
