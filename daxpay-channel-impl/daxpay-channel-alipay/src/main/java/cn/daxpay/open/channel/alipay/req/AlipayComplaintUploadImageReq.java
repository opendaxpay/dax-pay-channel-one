package cn.daxpay.open.channel.alipay.req;

import cn.daxpay.open.channel.alipay.config.AlipaySdkCredential;
import lombok.Data;

/// # 支付宝投诉凭证图片上传请求
///
/// 调用 `alipay.security.risk.complaint.file.upload` 上传商家处理凭证图片,
/// 返回(fileUrl, fileKey)供留言接口引用。
@Data
public class AlipayComplaintUploadImageReq {

    /// 图片文件名(含扩展名)
    private String fileName;

    /// 图片内容(Base64)
    private String fileBase64;

    /// 通道调用凭证
    private AlipaySdkCredential credential;
}
