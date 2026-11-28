package cn.daxpay.open.channel.wechat.req;

import cn.daxpay.open.channel.wechat.config.WechatSdkCredential;
import lombok.Data;

/// # 微信投诉凭证图片上传请求
///
/// 上传商家处理凭证图片(/v3/merchant-service/images/upload), 返回 media_id 供回复引用。
/// 通道约束: 支持 JPG/BMP/PNG, 单张不超过 2MB。
@Data
public class WechatComplaintUploadImageReq {

    /// 图片文件名(含扩展名)
    private String fileName;

    /// 图片内容(Base64)
    private String fileBase64;

    /// 通道调用凭证
    private WechatSdkCredential credential;
}
