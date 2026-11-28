package cn.daxpay.open.channel.alipay.req;

import cn.daxpay.open.channel.alipay.config.AlipaySdkCredential;
import lombok.Data;

import java.util.List;

/// # 支付宝投诉留言回复请求
///
/// 调用 `alipay.security.risk.complaint.reply.send` 对消费者留言。
/// imageItems 元素为文件上传接口返回的(fileUrl, fileKey)对。
@Data
public class AlipayComplaintReplyReq {

    /// 投诉工单ID(支付宝投诉主键)
    private String complaintId;

    /// 留言内容
    private String content;

    /// 留言附件图片(fileUrl/fileKey 对, 经上传接口取得, 可空)
    private List<ImageItem> imageItems;

    /// 通道调用凭证
    private AlipaySdkCredential credential;

    /// 留言附件图片项
    @Data
    public static class ImageItem {

        /// 图片 URL(上传接口返回 fileUrl)
        private String imgUrl;

        /// 图片标识(上传接口返回 fileKey)
        private String imgUrlKey;
    }
}
