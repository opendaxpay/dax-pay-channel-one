package cn.daxpay.open.channel.alipay.controller;

import cn.daxpay.open.channel.alipay.req.AlipayComplaintDetailReq;
import cn.daxpay.open.channel.alipay.req.AlipayComplaintFinishReq;
import cn.daxpay.open.channel.alipay.req.AlipayComplaintListReq;
import cn.daxpay.open.channel.alipay.req.AlipayComplaintReplyReq;
import cn.daxpay.open.channel.alipay.req.AlipayComplaintUploadImageReq;
import cn.daxpay.open.channel.alipay.resp.AlipayComplaintItemResp;
import cn.daxpay.open.channel.alipay.resp.AlipayComplaintListResp;
import cn.daxpay.open.channel.alipay.resp.AlipayComplaintUploadImageResp;
import cn.daxpay.open.channel.alipay.service.complaint.AlipayComplaintService;
import cn.daxpay.open.platform.core.result.DaxResult;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/// # 支付宝通道投诉接收接口
///
/// 接收主应用转发的支付宝消费者投诉(alipay.security.risk.complaint.*)操作请求。
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/channel/alipay/complaint")
public class AlipayComplaintController {

    private final AlipayComplaintService alipayComplaintService;

    /// 投诉列表查询(时间窗分页聚合)
    @PostMapping("/list")
    public DaxResult<AlipayComplaintListResp> list(@Valid @RequestBody AlipayComplaintListReq req) {
        return DaxResult.ok(alipayComplaintService.list(req));
    }

    /// 单笔投诉查询(按投诉工单ID回查)
    @PostMapping("/detail")
    public DaxResult<AlipayComplaintItemResp> detail(@Valid @RequestBody AlipayComplaintDetailReq req) {
        return DaxResult.ok(alipayComplaintService.detail(req));
    }

    /// 留言回复
    @PostMapping("/reply")
    public DaxResult<Void> reply(@Valid @RequestBody AlipayComplaintReplyReq req) {
        alipayComplaintService.reply(req);
        return DaxResult.ok(null);
    }

    /// 处理完结
    @PostMapping("/finish")
    public DaxResult<Void> finish(@Valid @RequestBody AlipayComplaintFinishReq req) {
        alipayComplaintService.finish(req);
        return DaxResult.ok(null);
    }

    /// 凭证图片上传
    @PostMapping("/upload-image")
    public DaxResult<AlipayComplaintUploadImageResp> uploadImage(@Valid @RequestBody AlipayComplaintUploadImageReq req) {
        return DaxResult.ok(alipayComplaintService.uploadImage(req));
    }
}
