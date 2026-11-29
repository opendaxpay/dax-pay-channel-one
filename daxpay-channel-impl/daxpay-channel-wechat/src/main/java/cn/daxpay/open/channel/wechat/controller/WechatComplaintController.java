package cn.daxpay.open.channel.wechat.controller;

import cn.daxpay.open.channel.wechat.req.WechatComplaintDetailReq;
import cn.daxpay.open.channel.wechat.req.WechatComplaintDownloadImageReq;
import cn.daxpay.open.channel.wechat.req.WechatComplaintFinishReq;
import cn.daxpay.open.channel.wechat.req.WechatComplaintListReq;
import cn.daxpay.open.channel.wechat.req.WechatComplaintNotifyUrlQueryReq;
import cn.daxpay.open.channel.wechat.req.WechatComplaintNotifyUrlReq;
import cn.daxpay.open.channel.wechat.req.WechatComplaintReplyReq;
import cn.daxpay.open.channel.wechat.req.WechatComplaintUploadImageReq;
import cn.daxpay.open.channel.wechat.resp.WechatComplaintImageResp;
import cn.daxpay.open.channel.wechat.resp.WechatComplaintItemResp;
import cn.daxpay.open.channel.wechat.resp.WechatComplaintListResp;
import cn.daxpay.open.channel.wechat.resp.WechatComplaintNotifyUrlResp;
import cn.daxpay.open.channel.wechat.service.complaint.WechatComplaintService;
import cn.daxpay.open.platform.core.result.DaxResult;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/// # 微信通道投诉接收接口
///
/// 接收主应用转发的微信支付商户投诉 v2(complaints-v2)操作请求。
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/channel/wechat/complaint")
public class WechatComplaintController {

    private final WechatComplaintService wechatComplaintService;

    /// 投诉列表查询(时间窗分页聚合, 含协商历史)
    @PostMapping("/list")
    public DaxResult<WechatComplaintListResp> list(@Valid @RequestBody WechatComplaintListReq req) {
        return DaxResult.ok(wechatComplaintService.list(req));
    }

    /// 投诉单详情查询(按通道投诉单号回查单笔, 含协商历史)
    @PostMapping("/detail")
    public DaxResult<WechatComplaintItemResp> detail(@Valid @RequestBody WechatComplaintDetailReq req) {
        return DaxResult.ok(wechatComplaintService.detail(req));
    }

    /// 留言回复
    @PostMapping("/reply")
    public DaxResult<Void> reply(@Valid @RequestBody WechatComplaintReplyReq req) {
        wechatComplaintService.reply(req);
        return DaxResult.ok(null);
    }

    /// 反馈处理完成
    @PostMapping("/finish")
    public DaxResult<Void> finish(@Valid @RequestBody WechatComplaintFinishReq req) {
        wechatComplaintService.finish(req);
        return DaxResult.ok(null);
    }

    /// 凭证图片上传
    @PostMapping("/upload-image")
    public DaxResult<WechatComplaintImageResp> uploadImage(@Valid @RequestBody WechatComplaintUploadImageReq req) {
        return DaxResult.ok(wechatComplaintService.uploadImage(req));
    }

    /// 用户投诉图片代理下载
    @PostMapping("/download-image")
    public DaxResult<WechatComplaintImageResp> downloadImage(@Valid @RequestBody WechatComplaintDownloadImageReq req) {
        return DaxResult.ok(wechatComplaintService.downloadImage(req));
    }

    /// 投诉通知地址注册
    @PostMapping("/notify-url/add")
    public DaxResult<WechatComplaintNotifyUrlResp> addNotifyUrl(@Valid @RequestBody WechatComplaintNotifyUrlReq req) {
        return DaxResult.ok(wechatComplaintService.addNotifyUrl(req));
    }

    /// 投诉通知地址查询
    @PostMapping("/notify-url/get")
    public DaxResult<WechatComplaintNotifyUrlResp> getNotifyUrl(@Valid @RequestBody WechatComplaintNotifyUrlQueryReq req) {
        return DaxResult.ok(wechatComplaintService.getNotifyUrl(req));
    }

    /// 投诉通知地址删除
    @PostMapping("/notify-url/delete")
    public DaxResult<Void> deleteNotifyUrl(@Valid @RequestBody WechatComplaintNotifyUrlQueryReq req) {
        wechatComplaintService.deleteNotifyUrl(req);
        return DaxResult.ok(null);
    }
}
