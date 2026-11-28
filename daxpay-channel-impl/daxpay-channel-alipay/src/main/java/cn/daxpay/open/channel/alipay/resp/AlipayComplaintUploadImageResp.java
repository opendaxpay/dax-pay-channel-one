package cn.daxpay.open.channel.alipay.resp;

import lombok.Data;
import lombok.experimental.Accessors;

/// # 支付宝投诉凭证图片上传响应
///
/// `alipay.security.risk.complaint.file.upload` 返回的(fileUrl, fileKey)对,
/// 留言接口引用上传结果时使用。
@Data
@Accessors(chain = true)
public class AlipayComplaintUploadImageResp {

    /// 图片 URL(file_url)
    private String fileUrl;

    /// 图片标识(file_key)
    private String fileKey;
}
