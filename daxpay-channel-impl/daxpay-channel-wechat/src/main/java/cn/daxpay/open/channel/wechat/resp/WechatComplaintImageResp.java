package cn.daxpay.open.channel.wechat.resp;

import lombok.Data;
import lombok.experimental.Accessors;

/// # 微信投诉图片传输响应
///
/// 上传返回 media_id; 下载返回图片字节 Base64。
@Data
@Accessors(chain = true)
public class WechatComplaintImageResp {

    /// 上传结果: 图片 media_id(回复时引用)
    private String mediaId;

    /// 下载结果: 图片内容(Base64)
    private String fileBase64;
}
