package cn.daxpay.open.channel.alipay.service.complaint;

import cn.daxpay.open.channel.alipay.config.AlipaySdkConfig;
import cn.daxpay.open.channel.alipay.req.AlipayComplaintDetailReq;
import cn.daxpay.open.channel.alipay.req.AlipayComplaintFinishReq;
import cn.daxpay.open.channel.alipay.req.AlipayComplaintListReq;
import cn.daxpay.open.channel.alipay.req.AlipayComplaintReplyReq;
import cn.daxpay.open.channel.alipay.req.AlipayComplaintUploadImageReq;
import cn.daxpay.open.channel.alipay.resp.AlipayComplaintItemResp;
import cn.daxpay.open.channel.alipay.resp.AlipayComplaintListResp;
import cn.daxpay.open.channel.alipay.resp.AlipayComplaintUploadImageResp;
import cn.daxpay.open.platform.core.exception.ChannelErrorCode;
import cn.daxpay.open.platform.core.exception.ChannelServiceException;
import cn.daxpay.open.platform.core.exception.SdkCallException;
import cn.hutool.core.codec.Base64;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.AlipayConstants;
import com.alipay.api.FileItem;
import com.alipay.api.domain.AlipaySecurityRiskComplaintInfoQueryModel;
import com.alipay.api.domain.ComplaintInfoQueryResponse;
import com.alipay.api.domain.ComplaintTradeInfo;
import com.alipay.api.request.AlipaySecurityRiskComplaintFileUploadRequest;
import com.alipay.api.request.AlipaySecurityRiskComplaintInfoBatchqueryRequest;
import com.alipay.api.request.AlipaySecurityRiskComplaintInfoQueryRequest;
import com.alipay.api.request.AlipaySecurityRiskComplaintProcessFinishRequest;
import com.alipay.api.request.AlipaySecurityRiskComplaintReplySendRequest;
import com.alipay.api.response.AlipaySecurityRiskComplaintFileUploadResponse;
import com.alipay.api.response.AlipaySecurityRiskComplaintInfoBatchqueryResponse;
import com.alipay.api.response.AlipaySecurityRiskComplaintInfoQueryResponse;
import com.alipay.api.response.AlipaySecurityRiskComplaintProcessFinishResponse;
import com.alipay.api.response.AlipaySecurityRiskComplaintReplySendResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/// # 支付宝通道投诉服务
///
/// 对接 RiskGO 消费者投诉系列接口(alipay.security.risk.complaint.*):
/// 列表批量查询(轮询同步)/ 单笔查询(回调与未完结单刷新) / 留言回复 / 处理完结 / 凭证图片上传。
///
/// ## 状态映射(支付宝原始状态 → 统一状态机)
/// 支付宝状态值含 FINISH/CLOSE 判定为已完结; 其余按是否已有商家处理痕迹
/// (processMessage/processCode 非空)区分 处理中/待处理。
///
/// ## 时间口径
/// 查询参数按东八区格式化上送; 返回的 SDK Date 统一转为 +08:00 偏移的 [OffsetDateTime],
/// 不使用系统默认时区(部署时区可能非东八区)。
@Slf4j
@Service
public class AlipayComplaintService {

    /// 批量查询分页大小(支付宝上限 20)
    private static final int PAGE_SIZE = 20;

    /// 网关时间参数格式(东八区本地字面量, 格式化前先折算 +08:00)
    private static final DateTimeFormatter GATEWAY_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /// 东八区固定偏移(业务时区基线)
    private static final ZoneOffset CST = ZoneOffset.ofHours(8);

    /// 统一状态常量(与主应用 ComplaintStatusEnum 对齐)
    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_PROCESSING = "processing";
    private static final String STATUS_FINISHED = "finished";

    /// 完结处理码兜底值
    private static final String DEFAULT_PROCESS_CODE = "REFUND_SUCCESS";

    /// 投诉理由截断长度(入库摘要列)
    private static final int REASON_MAX_LEN = 200;

    /// 分页拉取投诉列表(时间窗内全量聚合)
    public AlipayComplaintListResp list(AlipayComplaintListReq req) {
        AlipayClient client = AlipaySdkConfig.buildClient(req.getCredential());
        AlipayComplaintListResp resp = new AlipayComplaintListResp();
        int pageNum = 1;
        while (true) {
            JSONObject biz = new JSONObject();
            biz.set("current_page_num", pageNum);
            biz.set("page_size", PAGE_SIZE);
            if (req.getStartTime() != null) {
                biz.set("gmt_complaint_start", toGatewayTime(req.getStartTime()));
            }
            if (req.getEndTime() != null) {
                biz.set("gmt_complaint_end", toGatewayTime(req.getEndTime()));
            }
            AlipaySecurityRiskComplaintInfoBatchqueryRequest request =
                    new AlipaySecurityRiskComplaintInfoBatchqueryRequest();
            request.setBizContent(JSONUtil.toJsonStr(biz));
            // 服务商模式: 注入应用授权令牌
            if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
                request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
            }

            AlipaySecurityRiskComplaintInfoBatchqueryResponse response;
            try {
                response = AlipaySdkConfig.execute(client, req.getCredential(), request);
            } catch (AlipayApiException e) {
                log.error("支付宝投诉列表查询异常: page={}, err={}", pageNum, e.getErrMsg());
                throw new SdkCallException(e.getErrMsg(), e);
            }
            if (!response.isSuccess()) {
                log.error("支付宝投诉列表查询失败: code={}, subCode={}, subMsg={}",
                        response.getCode(), response.getSubCode(), response.getSubMsg());
                throw new SdkCallException(StrUtil.blankToDefault(response.getSubMsg(), response.getMsg()));
            }
            List<ComplaintInfoQueryResponse> complaintList = response.getComplaintList();
            if (complaintList == null || complaintList.isEmpty()) {
                break;
            }
            for (ComplaintInfoQueryResponse item : complaintList) {
                resp.getItems().add(toItem(item));
            }
            // 拉满 totalSize 即止
            long total = response.getTotalSize() == null ? 0 : response.getTotalSize();
            if ((long) pageNum * PAGE_SIZE >= total) {
                break;
            }
            pageNum++;
        }
        return resp;
    }

    /// 单笔投诉查询(alipay.security.risk.complaint.info.query)
    ///
    /// 按投诉工单ID回查单笔投诉详情; 入参 complainId 即列表同步回传的 id 字符串。
    public AlipayComplaintItemResp detail(AlipayComplaintDetailReq req) {
        AlipayClient client = AlipaySdkConfig.buildClient(req.getCredential());
        AlipaySecurityRiskComplaintInfoQueryModel model = new AlipaySecurityRiskComplaintInfoQueryModel();
        model.setComplainId(req.getComplaintId());
        AlipaySecurityRiskComplaintInfoQueryRequest request = new AlipaySecurityRiskComplaintInfoQueryRequest();
        request.setBizModel(model);
        // 服务商模式: 注入应用授权令牌
        if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
            request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
        }

        AlipaySecurityRiskComplaintInfoQueryResponse response;
        try {
            response = AlipaySdkConfig.execute(client, req.getCredential(), request);
        } catch (AlipayApiException e) {
            log.error("支付宝投诉单笔查询异常: complaintId={}, err={}", req.getComplaintId(), e.getErrMsg());
            throw new SdkCallException(e.getErrMsg(), e);
        }
        if (!response.isSuccess()) {
            log.error("支付宝投诉单笔查询失败: complaintId={}, code={}, subCode={}, subMsg={}",
                    req.getComplaintId(), response.getCode(), response.getSubCode(), response.getSubMsg());
            throw new SdkCallException(StrUtil.blankToDefault(response.getSubMsg(), response.getMsg()));
        }
        return toItem(response);
    }

    /// 留言回复(alipay.security.risk.complaint.reply.send)
    public void reply(AlipayComplaintReplyReq req) {
        long recordId = parseComplaintId(req.getComplaintId());
        AlipayClient client = AlipaySdkConfig.buildClient(req.getCredential());
        JSONObject biz = new JSONObject();
        biz.set("record_id", recordId);
        biz.set("reply_content", req.getContent());
        if (req.getImageItems() != null && !req.getImageItems().isEmpty()) {
            JSONArray images = new JSONArray();
            for (AlipayComplaintReplyReq.ImageItem image : req.getImageItems()) {
                JSONObject img = new JSONObject();
                img.set("img_url", image.getImgUrl());
                img.set("img_url_key", image.getImgUrlKey());
                images.add(img);
            }
            biz.set("image_list", images);
        }
        AlipaySecurityRiskComplaintReplySendRequest request = new AlipaySecurityRiskComplaintReplySendRequest();
        request.setBizContent(JSONUtil.toJsonStr(biz));
        if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
            request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
        }
        try {
            AlipaySecurityRiskComplaintReplySendResponse response =
                    AlipaySdkConfig.execute(client, req.getCredential(), request);
            if (!response.isSuccess()) {
                log.error("支付宝投诉留言回复失败: complaintId={}, code={}, subCode={}, subMsg={}",
                        req.getComplaintId(), response.getCode(), response.getSubCode(), response.getSubMsg());
                throw new SdkCallException(StrUtil.blankToDefault(response.getSubMsg(), response.getMsg()));
            }
        } catch (AlipayApiException e) {
            log.error("支付宝投诉留言回复异常: complaintId={}", req.getComplaintId(), e);
            throw new SdkCallException(e.getErrMsg(), e);
        }
    }

    /// 处理完结(alipay.security.risk.complaint.process.finish)
    public void finish(AlipayComplaintFinishReq req) {
        long recordId = parseComplaintId(req.getComplaintId());
        AlipayClient client = AlipaySdkConfig.buildClient(req.getCredential());
        JSONObject biz = new JSONObject();
        biz.set("id_list", List.of(recordId));
        // 处理码为空时兜底退款成功(支付宝要求必填)
        biz.set("process_code", StrUtil.blankToDefault(req.getProcessCode(), DEFAULT_PROCESS_CODE));
        if (StrUtil.isNotBlank(req.getRemark())) {
            biz.set("remark", req.getRemark());
        }
        AlipaySecurityRiskComplaintProcessFinishRequest request =
                new AlipaySecurityRiskComplaintProcessFinishRequest();
        request.setBizContent(JSONUtil.toJsonStr(biz));
        if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
            request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
        }
        try {
            AlipaySecurityRiskComplaintProcessFinishResponse response =
                    AlipaySdkConfig.execute(client, req.getCredential(), request);
            if (!response.isSuccess()) {
                log.error("支付宝投诉完结失败: complaintId={}, code={}, subCode={}, subMsg={}",
                        req.getComplaintId(), response.getCode(), response.getSubCode(), response.getSubMsg());
                throw new SdkCallException(StrUtil.blankToDefault(response.getSubMsg(), response.getMsg()));
            }
        } catch (AlipayApiException e) {
            log.error("支付宝投诉完结异常: complaintId={}", req.getComplaintId(), e);
            throw new SdkCallException(e.getErrMsg(), e);
        }
    }

    /// 凭证图片上传(alipay.security.risk.complaint.file.upload)
    public AlipayComplaintUploadImageResp uploadImage(AlipayComplaintUploadImageReq req) {
        AlipayClient client = AlipaySdkConfig.buildClient(req.getCredential());
        AlipaySecurityRiskComplaintFileUploadRequest request = new AlipaySecurityRiskComplaintFileUploadRequest();
        request.setFileContent(new FileItem(req.getFileName(), Base64.decode(req.getFileBase64())));
        if (StrUtil.isNotBlank(req.getCredential().getAppAuthToken())) {
            request.putOtherTextParam(AlipayConstants.APP_AUTH_TOKEN, req.getCredential().getAppAuthToken());
        }
        try {
            AlipaySecurityRiskComplaintFileUploadResponse response =
                    AlipaySdkConfig.execute(client, req.getCredential(), request);
            if (!response.isSuccess()) {
                log.error("支付宝投诉凭证图片上传失败: code={}, subCode={}, subMsg={}",
                        response.getCode(), response.getSubCode(), response.getSubMsg());
                throw new SdkCallException(StrUtil.blankToDefault(response.getSubMsg(), response.getMsg()));
            }
            return new AlipayComplaintUploadImageResp()
                    .setFileUrl(response.getFileUrl())
                    .setFileKey(response.getFileKey());
        } catch (AlipayApiException e) {
            log.error("支付宝投诉凭证图片上传异常: fileName={}", req.getFileName(), e);
            throw new SdkCallException(e.getErrMsg(), e);
        } catch (ChannelServiceException e) {
            // 业务失败已按 SDK 调用失败透传, 不再二次包装
            throw e;
        } catch (Exception e) {
            // Base64 解码失败等统一按 SDK 调用失败透传
            throw new SdkCallException(e.getMessage(), e);
        }
    }

    // ==================== 转换 ====================

    /// SDK 投诉详情 → 标准化条目
    private AlipayComplaintItemResp toItem(ComplaintInfoQueryResponse item) {
        AlipayComplaintItemResp resp = new AlipayComplaintItemResp()
                .setChannelComplaintId(item.getId() == null ? null : String.valueOf(item.getId()))
                .setTaskId(item.getTaskId())
                .setComplaintContent(item.getComplainContent())
                .setPayerName(item.getOppositeName())
                .setPayerContact(item.getContact())
                .setChannelStatus(item.getStatus())
                .setChannelStatusDesc(item.getStatusDescription())
                .setProcessMessage(item.getProcessMessage())
                .setUpgradeContent(item.getUpgradeContent());
        // 投诉理由摘要(全文截断)
        if (StrUtil.isNotBlank(item.getComplainContent())) {
            String reason = item.getComplainContent().length() > REASON_MAX_LEN
                    ? item.getComplainContent().substring(0, REASON_MAX_LEN) : item.getComplainContent();
            resp.setComplaintReason(reason);
        }
        // 标签拼接为投诉类型
        if (item.getLabelTagList() != null && !item.getLabelTagList().isEmpty()) {
            resp.setComplaintType(String.join(",", item.getLabelTagList()));
        }
        // 金额: 元字符串 → 分
        if (StrUtil.isNotBlank(item.getComplainAmount())) {
            try {
                resp.setAmount(new BigDecimal(item.getComplainAmount()).movePointRight(2).longValue());
            } catch (NumberFormatException ignore) {
                // 非数值金额原样忽略
            }
        }
        // 时间(SDK Date → +08:00 偏移)
        resp.setComplaintTime(toOffsetDateTime(item.getGmtComplain()))
                .setDeadline(toOffsetDateTime(item.getGmtOverdue()))
                .setFinishTime(toOffsetDateTime(item.getGmtProcess()));
        // 处理图片
        if (item.getProcessImgUrlList() != null) {
            resp.setProcessImgUrls(new ArrayList<>(item.getProcessImgUrlList()));
        }
        // 首条关联交易作为订单关联(out_no 为商家侧订单号, trade_no 为支付宝交易号)
        if (item.getComplaintTradeInfoList() != null && !item.getComplaintTradeInfoList().isEmpty()) {
            ComplaintTradeInfo tradeInfo = item.getComplaintTradeInfoList().get(0);
            resp.setOutTradeNo(tradeInfo.getOutNo())
                    .setOutOrderNo(tradeInfo.getTradeNo());
        }
        // 统一状态映射
        resp.setStatus(mapStatus(item));
        return resp;
    }

    /// SDK 单笔投诉详情 → 标准化条目
    ///
    /// 单笔查询响应为扁平对象, 字段与批量查询条目一致; 转接为批量条目后复用同一映射,
    /// 避免两份映射逻辑后续漂移。
    private AlipayComplaintItemResp toItem(AlipaySecurityRiskComplaintInfoQueryResponse item) {
        ComplaintInfoQueryResponse source = new ComplaintInfoQueryResponse();
        source.setId(item.getId());
        source.setTaskId(item.getTaskId());
        source.setComplainContent(item.getComplainContent());
        source.setOppositeName(item.getOppositeName());
        source.setContact(item.getContact());
        source.setStatus(item.getStatus());
        source.setStatusDescription(item.getStatusDescription());
        source.setProcessMessage(item.getProcessMessage());
        source.setProcessCode(item.getProcessCode());
        source.setComplainAmount(item.getComplainAmount());
        source.setLabelTagList(item.getLabelTagList());
        source.setGmtComplain(item.getGmtComplain());
        source.setGmtOverdue(item.getGmtOverdue());
        source.setGmtProcess(item.getGmtProcess());
        source.setProcessImgUrlList(item.getProcessImgUrlList());
        source.setComplaintTradeInfoList(item.getComplaintTradeInfoList());
        source.setUpgradeContent(item.getUpgradeContent());
        AlipayComplaintItemResp resp = toItem(source);
        // 投诉详情链接仅单笔查询返回(批量查询无此字段)
        resp.setComplainUrl(item.getComplainUrl());
        return resp;
    }

    /// 统一状态映射: 含 FINISH/CLOSE 判定已完结; 否则按商家处理痕迹区分处理中/待处理
    private String mapStatus(ComplaintInfoQueryResponse item) {
        String channelStatus = item.getStatus();
        if (StrUtil.isNotBlank(channelStatus)) {
            String upper = channelStatus.toUpperCase();
            if (upper.contains("FINISH") || upper.contains("CLOSE")) {
                return STATUS_FINISHED;
            }
        }
        boolean hasProcessed = StrUtil.isNotBlank(item.getProcessMessage())
                || StrUtil.isNotBlank(item.getProcessCode());
        return hasProcessed ? STATUS_PROCESSING : STATUS_PENDING;
    }

    /// 解析投诉工单ID(支付宝投诉主键为数字, 非数字直接拒绝)
    private long parseComplaintId(String complaintId) {
        if (StrUtil.isBlank(complaintId)) {
            throw new ChannelServiceException(ChannelErrorCode.VALIDATE_PARAMS);
        }
        try {
            return Long.parseLong(complaintId);
        } catch (NumberFormatException e) {
            log.warn("支付宝投诉工单ID非法: complaintId={}", complaintId);
            throw new ChannelServiceException(ChannelErrorCode.VALIDATE_PARAMS);
        }
    }

    /// SDK Date → +08:00 偏移的 [OffsetDateTime](不依赖部署机系统时区)
    private OffsetDateTime toOffsetDateTime(Date date) {
        if (date == null) {
            return null;
        }
        return date.toInstant().atOffset(CST);
    }

    /// 时间窗 → 支付宝网关时间参数(先折算 +08:00 再格式化, 与实体时区语义解耦)
    private String toGatewayTime(OffsetDateTime time) {
        return GATEWAY_TIME.format(time.withOffsetSameInstant(CST));
    }
}
