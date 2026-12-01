package cn.daxpay.open.channel.wechat.service.complaint;

import cn.daxpay.open.channel.wechat.config.WechatSdkConfig;
import cn.daxpay.open.channel.wechat.config.WechatSdkCredential;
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
import cn.daxpay.open.channel.wechat.resp.WechatComplaintNegoItemResp;
import cn.daxpay.open.channel.wechat.resp.WechatComplaintNotifyUrlResp;
import cn.daxpay.open.platform.core.exception.ChannelErrorCode;
import cn.daxpay.open.platform.core.exception.ChannelRateLimitException;
import cn.daxpay.open.platform.core.exception.ChannelServiceException;
import cn.daxpay.open.platform.core.exception.SdkCallException;
import cn.hutool.core.codec.Base64;
import cn.hutool.core.util.StrUtil;
import com.github.binarywang.wxpay.bean.complaint.CompleteRequest;
import com.github.binarywang.wxpay.bean.complaint.ComplaintDetailRequest;
import com.github.binarywang.wxpay.bean.complaint.ComplaintDetailResult;
import com.github.binarywang.wxpay.bean.complaint.ComplaintNotifyUrlRequest;
import com.github.binarywang.wxpay.bean.complaint.ComplaintNotifyUrlResult;
import com.github.binarywang.wxpay.bean.complaint.ComplaintRequest;
import com.github.binarywang.wxpay.bean.complaint.ComplaintResult;
import com.github.binarywang.wxpay.bean.complaint.NegotiationHistoryRequest;
import com.github.binarywang.wxpay.bean.complaint.NegotiationHistoryResult;
import com.github.binarywang.wxpay.bean.complaint.ResponseRequest;
import com.github.binarywang.wxpay.bean.media.ImageUploadResult;
import com.github.binarywang.wxpay.exception.WxPayException;
import com.github.binarywang.wxpay.service.WxPayService;
import com.github.binarywang.wxpay.v3.WxPayV3DownloadHttpGet;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.Header;
import org.apache.http.HttpHeaders;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.util.EntityUtils;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/// # 微信通道投诉服务
///
/// 对接微信支付商户投诉 v2(complaints-v2)系列接口:
/// 列表查询(轮询同步, 逐单附带协商历史)/ 留言回复 / 反馈完成 / 凭证图片上传与用户图片代理下载。
///
/// ## 被诉商户号(complainted_mchid)
/// 服务商模式传特约商户号(sub_mchid); 直连模式传商户自身商户号。
/// 微信投诉 v2 的列表/回复/完结接口均要求携带该值(直连模式省略会被微信以必填项缺失拒绝)。
///
/// ## 状态映射
/// complaint_state: PENDING → pending / PROCESSING(PROGRESSING) → processing / PROCESSED(RESOLVED) → finished。
///
/// ## 时间口径
/// 微信 V3 返回 RFC3339(带时区偏移)直接解析为 [OffsetDateTime];
/// 无偏移字面量按东八区墙钟解析后附加 +08:00 偏移(实体/DTO 不使用 LocalDateTime 作为最终类型)。
@Slf4j
@Service
public class WechatComplaintService {

    /// 投诉列表分页大小(微信上限 50)
    private static final int PAGE_SIZE = 50;

    /// 协商历史分页大小(微信上限 100)
    private static final int NEGO_PAGE_SIZE = 100;

    /// 查询日期参数格式(微信 complaints-v2 要求 yyyy-MM-dd)
    private static final DateTimeFormatter DATE_PARAM = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /// 无偏移时间字面量兜底格式(东八区墙钟)
    private static final DateTimeFormatter FALLBACK_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /// 东八区固定偏移(业务时区基线)
    private static final ZoneOffset CST = ZoneOffset.ofHours(8);

    /// 统一状态常量(与主应用 ComplaintStatusEnum 对齐)
    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_PROCESSING = "processing";
    private static final String STATUS_FINISHED = "finished";

    /// 协商方向常量
    private static final String DIRECTION_USER = "user";
    private static final String DIRECTION_MERCHANT = "merchant";

    /// 投诉理由截断长度
    private static final int REASON_MAX_LEN = 200;

    /// 回复内容最大长度(微信通道约束)
    private static final int RESPONSE_CONTENT_MAX_LEN = 500;

    /// 回复图片最大张数(微信通道约束)
    private static final int RESPONSE_IMAGES_MAX_SIZE = 4;

    /// 投诉图片资源接口前缀(media_id 下载须拼接为官方地址, 由 SDK 按商户凭证签名)
    private static final String COMPLAINT_IMAGE_URL_PREFIX =
            "https://api.mch.weixin.qq.com/v3/merchant-service/images/";

    /// 分页拉取投诉列表(时间窗内全量聚合, 每条附带协商历史)
    public WechatComplaintListResp list(WechatComplaintListReq req) {
        WxPayService service = WechatSdkConfig.buildComplaintService(req.getCredential());
        WechatComplaintListResp resp = new WechatComplaintListResp();
        int offset = 0;
        while (true) {
            ComplaintRequest request = new ComplaintRequest();
            request.setLimit(PAGE_SIZE);
            request.setOffset(offset);
            if (req.getStartTime() != null) {
                request.setBeginDate(toDateParam(req.getStartTime()));
            }
            if (req.getEndTime() != null) {
                request.setEndDate(toDateParam(req.getEndTime()));
            }
            // 被诉商户号: 服务商模式为特约商户号, 直连模式为商户自身商户号
            // (WxJava 列表请求会无条件拼接该查询参数, 不设置时会拼成 complained_mchid=null)
            request.setComplaintedMchid(this.resolveComplaintedMchid(req.getCredential()));
            ComplaintResult result;
            try {
                result = service.getComplaintsService().queryComplaints(request);
            } catch (WxPayException e) {
                this.throwIfRateLimited(e);
                log.error("微信投诉列表查询失败: offset={}", offset, e);
                throw new SdkCallException(e.getMessage(), e);
            } catch (Exception e) {
                // BadPaddingException 等解密异常统一按 SDK 调用失败透传
                throw new SdkCallException(e.getMessage(), e);
            }
            List<ComplaintDetailResult> data = result == null ? null : result.getData();
            if (data == null || data.isEmpty()) {
                break;
            }
            for (ComplaintDetailResult detail : data) {
                WechatComplaintItemResp item = toItem(detail);
                // 协商历史逐单拉取(定时轮询可关闭以降低调用量; 时间线由主应用按 log_id 幂等落库)
                if (!Boolean.FALSE.equals(req.getWithNegos())) {
                    item.setNegos(queryNegotiations(service, detail.getComplaintId()));
                }
                resp.getItems().add(item);
            }
            Integer total = result.getTotalCount();
            if (total == null || offset + data.size() >= total) {
                break;
            }
            offset += data.size();
        }
        return resp;
    }

    /// 查询单笔投诉详情(按 complaint_id 回查, 附带协商历史全量)
    ///
    /// 服务商模式查询详情 URL 仅含 complaint_id, 不额外拼 complainedt_mchid;
    /// 通道侧投诉单不存在时按 SDK 调用失败口径抛出(由调用方按异常提示)。
    public WechatComplaintItemResp detail(WechatComplaintDetailReq req) {
        WxPayService service = WechatSdkConfig.buildComplaintService(req.getCredential());
        ComplaintDetailRequest detailReq = new ComplaintDetailRequest();
        detailReq.setComplaintId(req.getComplaintId());
        ComplaintDetailResult result;
        try {
            result = service.getComplaintsService().getComplaint(detailReq);
        } catch (WxPayException e) {
            this.throwIfRateLimited(e);
            log.error("微信投诉详情查询失败: complaintId={}", req.getComplaintId(), e);
            throw new SdkCallException(e.getMessage(), e);
        } catch (Exception e) {
            // BadPaddingException 等解密异常统一按 SDK 调用失败透传
            throw new SdkCallException(e.getMessage(), e);
        }
        if (result == null) {
            // 通道未返回详情视为调用异常, 不吞成 null
            throw new SdkCallException("微信投诉详情查询无返回: " + req.getComplaintId());
        }
        WechatComplaintItemResp item = toItem(result);
        // 协商历史逐单拉取(时间线由主应用按 log_id 幂等落库)
        item.setNegos(queryNegotiations(service, req.getComplaintId()));
        return item;
    }

    /// 拉取单条投诉的协商历史(全量分页, 失败返回已拉部分不阻断整体同步)
    private List<WechatComplaintNegoItemResp> queryNegotiations(WxPayService service, String complaintId) {
        List<WechatComplaintNegoItemResp> negos = new ArrayList<>();
        int offset = 0;
        while (true) {
            NegotiationHistoryRequest request = new NegotiationHistoryRequest();
            request.setComplaintId(complaintId);
            request.setLimit(NEGO_PAGE_SIZE);
            request.setOffset(offset);
            NegotiationHistoryResult result;
            try {
                result = service.getComplaintsService().queryNegotiationHistorys(request);
            } catch (WxPayException e) {
                log.warn("微信投诉协商历史拉取失败: complaintId={}, err={}", complaintId, e.getMessage());
                return negos;
            }
            List<NegotiationHistoryResult.NegotiationHistory> data = result == null ? null : result.getData();
            if (data == null || data.isEmpty()) {
                break;
            }
            for (NegotiationHistoryResult.NegotiationHistory history : data) {
                negos.add(toNegoItem(history));
            }
            Integer total = result.getTotalCount();
            if (total == null || offset + data.size() >= total) {
                break;
            }
            offset += data.size();
        }
        return negos;
    }

    /// 留言回复(submitResponse)
    public void reply(WechatComplaintReplyReq req) {
        // 通道约束: 回复内容必填且不超过 500 字, 回复图片不超过 4 张
        if (StrUtil.isBlank(req.getContent()) || req.getContent().length() > RESPONSE_CONTENT_MAX_LEN) {
            log.warn("微信投诉回复内容非法: complaintId={}, length={}",
                    req.getComplaintId(), StrUtil.length(req.getContent()));
            throw new ChannelServiceException(ChannelErrorCode.VALIDATE_PARAMS);
        }
        if (req.getImageMediaIds() != null && req.getImageMediaIds().size() > RESPONSE_IMAGES_MAX_SIZE) {
            log.warn("微信投诉回复图片超限: complaintId={}, size={}",
                    req.getComplaintId(), req.getImageMediaIds().size());
            throw new ChannelServiceException(ChannelErrorCode.VALIDATE_PARAMS);
        }
        WxPayService service = WechatSdkConfig.buildComplaintService(req.getCredential());
        ResponseRequest request = new ResponseRequest();
        request.setComplaintId(req.getComplaintId());
        // 被诉商户号: 微信要求 body 必带, 服务商模式为特约商户号, 直连模式为商户自身商户号
        request.setComplaintedMchid(this.resolveComplaintedMchid(req.getCredential()));
        request.setResponseContent(req.getContent());
        if (req.getImageMediaIds() != null && !req.getImageMediaIds().isEmpty()) {
            request.setResponseImages(req.getImageMediaIds());
        }
        try {
            service.getComplaintsService().submitResponse(request);
        } catch (WxPayException e) {
            this.throwIfRateLimited(e);
            log.error("微信投诉留言回复失败: complaintId={}", req.getComplaintId(), e);
            throw new SdkCallException(e.getMessage(), e);
        }
    }

    /// 反馈处理完成(complete)
    public void finish(WechatComplaintFinishReq req) {
        WxPayService service = WechatSdkConfig.buildComplaintService(req.getCredential());
        CompleteRequest request = new CompleteRequest();
        request.setComplaintId(req.getComplaintId());
        // 被诉商户号: 微信要求 body 必带, 服务商模式为特约商户号, 直连模式为商户自身商户号
        request.setComplaintedMchid(this.resolveComplaintedMchid(req.getCredential()));
        try {
            service.getComplaintsService().complete(request);
        } catch (WxPayException e) {
            this.throwIfRateLimited(e);
            log.error("微信投诉完结失败: complaintId={}", req.getComplaintId(), e);
            throw new SdkCallException(e.getMessage(), e);
        }
    }

    /// 凭证图片上传(images/upload, 返回 media_id)
    public WechatComplaintImageResp uploadImage(WechatComplaintUploadImageReq req) {
        WxPayService service = WechatSdkConfig.buildComplaintService(req.getCredential());
        try (InputStream in = new ByteArrayInputStream(Base64.decode(req.getFileBase64()))) {
            ImageUploadResult result = service.getComplaintsService().uploadResponseImage(in, req.getFileName());
            return new WechatComplaintImageResp().setMediaId(result.getMediaId());
        } catch (WxPayException e) {
            this.throwIfRateLimited(e);
            log.error("微信投诉凭证图片上传失败: fileName={}", req.getFileName(), e);
            throw new SdkCallException(e.getMessage(), e);
        } catch (Exception e) {
            // Base64 解码失败 / IO 异常统一按 SDK 调用失败透传
            throw new SdkCallException(e.getMessage(), e);
        }
    }

    /// 投诉图片代理下载(imageId 为临时 mediaUrl 或回复上传返回的 media_id)
    ///
    /// 不走 SDK downloadV3: 其返回的流在 try-with-resources 关闭响应后即不可读(实测 Socket closed),
    /// 这里自持客户端与响应生命周期, 读完字节再关闭。
    public WechatComplaintImageResp downloadImage(WechatComplaintDownloadImageReq req) {
        WxPayService service = WechatSdkConfig.buildComplaintService(req.getCredential());
        // 回复上传接口只返回 media_id 而非 URL, 下载须先转成官方资源接口地址; 临时 mediaUrl 原样透传
        String mediaUrl = req.getMediaUrl();
        if (StrUtil.isNotBlank(mediaUrl) && !StrUtil.startWithAnyIgnoreCase(mediaUrl, "http://", "https://")) {
            mediaUrl = COMPLAINT_IMAGE_URL_PREFIX + URLEncoder.encode(mediaUrl, StandardCharsets.UTF_8);
        }
        // 微信 V3 强制校验 Accept / User-Agent(缺失回 400 INVALID_REQUEST), 与 SDK 内部 configureRequest 对齐
        WxPayV3DownloadHttpGet httpGet = new WxPayV3DownloadHttpGet(mediaUrl);
        httpGet.addHeader(HttpHeaders.ACCEPT, "application/json");
        httpGet.addHeader(HttpHeaders.CONTENT_TYPE, "application/json");
        httpGet.addHeader("User-Agent", "DaxPay-Channel-One/1.0");
        if (StrUtil.isNotBlank(req.getCredential().getCertSerialNo())) {
            httpGet.addHeader("Wechatpay-Serial", req.getCredential().getCertSerialNo());
        }
        httpGet.setConfig(RequestConfig.custom()
                .setConnectionRequestTimeout(10_000)
                .setConnectTimeout(10_000)
                .setSocketTimeout(30_000)
                .build());
        try (CloseableHttpClient httpClient = service.getConfig().initApiV3HttpClient();
             CloseableHttpResponse response = httpClient.execute(httpGet)) {
            int statusCode = response.getStatusLine().getStatusCode();
            Header contentType = response.getFirstHeader(HttpHeaders.CONTENT_TYPE);
            boolean jsonContent = contentType != null && contentType.getValue() != null
                    && contentType.getValue().contains("application/json");
            if (statusCode == 200 && !jsonContent) {
                return new WechatComplaintImageResp()
                        .setFileBase64(Base64.encode(EntityUtils.toByteArray(response.getEntity())));
            }
            String body = response.getEntity() == null ? ""
                    : EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8);
            // 微信业务失败与限流均以 JSON 体返回, 需在子应用侧区分限流并透传
            if (StrUtil.containsAny(body, "FREQUENCY_LIMIT_EXCEED", "频率过快", "270924289")) {
                throw new ChannelRateLimitException(StrUtil.blankToDefault(body, "FREQUENCY_LIMIT_EXCEED"));
            }
            log.error("微信投诉图片下载失败: mediaUrl={}, status={}, body={}", mediaUrl, statusCode, body);
            throw new SdkCallException(StrUtil.blankToDefault(body, "微信投诉图片下载失败"));
        } catch (ChannelRateLimitException e) {
            throw e;
        } catch (Exception e) {
            log.error("微信投诉图片下载异常: mediaUrl={}", mediaUrl, e);
            throw new SdkCallException(e.getMessage(), e);
        }
    }

    // ==================== 投诉通知地址 ====================

    /// 注册商户投诉通知地址(notify-url, 微信仅接受 HTTPS 地址)
    ///
    /// 同一商户号只维护一个地址, 已存在时先删除再注册。
    public WechatComplaintNotifyUrlResp addNotifyUrl(WechatComplaintNotifyUrlReq req) {
        WxPayService service = WechatSdkConfig.buildComplaintService(req.getCredential());
        ComplaintNotifyUrlRequest request = new ComplaintNotifyUrlRequest();
        request.setUrl(req.getUrl());
        try {
            ComplaintNotifyUrlResult result = service.getComplaintsService().addComplaintNotifyUrl(request);
            return toNotifyUrlResp(result);
        } catch (WxPayException e) {
            this.throwIfRateLimited(e);
            log.error("微信投诉通知地址注册失败: url={}", req.getUrl(), e);
            throw new SdkCallException(e.getMessage(), e);
        }
    }

    /// 查询商户投诉通知地址(未注册时微信返回空地址)
    public WechatComplaintNotifyUrlResp getNotifyUrl(WechatComplaintNotifyUrlQueryReq req) {
        WxPayService service = WechatSdkConfig.buildComplaintService(req.getCredential());
        try {
            return toNotifyUrlResp(service.getComplaintsService().getComplaintNotifyUrl());
        } catch (WxPayException e) {
            this.throwIfRateLimited(e);
            log.error("微信投诉通知地址查询失败", e);
            throw new SdkCallException(e.getMessage(), e);
        }
    }

    /// 删除商户投诉通知地址
    public void deleteNotifyUrl(WechatComplaintNotifyUrlQueryReq req) {
        WxPayService service = WechatSdkConfig.buildComplaintService(req.getCredential());
        try {
            service.getComplaintsService().deleteComplaintNotifyUrl();
        } catch (WxPayException e) {
            this.throwIfRateLimited(e);
            log.error("微信投诉通知地址删除失败", e);
            throw new SdkCallException(e.getMessage(), e);
        }
    }

    // ==================== 转换 ====================

    /// 限流识别: 命中微信 429 错误码/官方数字码/文案时直接抛 [ChannelRateLimitException]
    ///
    /// 官方投诉错误码页对限流给出数字码 270924289, 实际接口返回 FREQUENCY_LIMIT_EXCEED, 两者都要识别;
    /// 主应用据此做商户维度冷却与指数退避, 不与普通 SDK 调用失败混淆。
    private void throwIfRateLimited(WxPayException e) {
        String errCode = e.getErrCode();
        String message = e.getMessage();
        if ("FREQUENCY_LIMIT_EXCEED".equalsIgnoreCase(errCode)
                || StrUtil.contains(message, "频率过快")
                || StrUtil.contains(message, "270924289")) {
            throw new ChannelRateLimitException(StrUtil.blankToDefault(message, errCode), e);
        }
    }

    /// 被诉商户号: 服务商模式取特约商户号(sub_mchid), 直连模式取商户自身商户号
    ///
    /// 微信投诉 v2 的列表/留言回复/反馈完成接口均要求携带该值;
    /// 直连模式凭证 subMchId 为空, 取 wxMchId(即被诉商户自身的商户号)。
    private String resolveComplaintedMchid(WechatSdkCredential credential) {
        return StrUtil.blankToDefault(credential.getSubMchId(), credential.getWxMchId());
    }

    /// SDK 投诉详情 → 标准化条目
    private WechatComplaintItemResp toItem(ComplaintDetailResult detail) {
        WechatComplaintItemResp resp = new WechatComplaintItemResp()
                .setChannelComplaintId(detail.getComplaintId())
                .setComplainedMchid(detail.getComplainedMchid())
                .setComplaintType(detail.getProblemType())
                .setPayerContact(detail.getPayerPhone())
                .setChannelStatus(detail.getComplaintState())
                .setStatus(mapStatus(detail.getComplaintState()));
        // 投诉内容与摘要(problem_description 优先, 兜底 complaint_detail)
        String content = StrUtil.blankToDefault(detail.getProblemDescription(), detail.getComplaintDetail());
        if (StrUtil.isNotBlank(content)) {
            resp.setComplaintContent(content);
            resp.setComplaintReason(content.length() > REASON_MAX_LEN
                    ? content.substring(0, REASON_MAX_LEN) : content);
        }
        // 首条关联交易作为订单关联
        ComplaintDetailResult.ComplaintOrder complaintOrder = null;
        if (detail.getComplaintOrderInfo() != null && !detail.getComplaintOrderInfo().isEmpty()) {
            complaintOrder = detail.getComplaintOrderInfo().get(0);
            resp.setOutTradeNo(complaintOrder.getOutTradeNo())
                    .setOutOrderNo(complaintOrder.getTransactionId());
        }
        // 金额(分): 申请退款金额优先(仅退款类投诉有值), 未申请退款时兜底关联订单金额, 避免列表金额空缺
        if (detail.getApplyRefundAmount() != null) {
            resp.setAmount(detail.getApplyRefundAmount().longValue());
        } else if (complaintOrder != null && complaintOrder.getAmount() != null) {
            resp.setAmount(complaintOrder.getAmount().longValue());
        }
        // 时间(投诉发生时间)
        resp.setComplaintTime(parseWxTime(detail.getComplaintTime()));
        // 用户投诉图片(临时 URL 列表)
        if (detail.getComplaintMediaList() != null) {
            for (ComplaintDetailResult.ComplaintMedia media : detail.getComplaintMediaList()) {
                if (media.getMediaUrl() != null) {
                    resp.getImageUrls().addAll(media.getMediaUrl());
                }
            }
        }
        return resp;
    }

    /// SDK 协商记录 → 标准化条目
    private WechatComplaintNegoItemResp toNegoItem(NegotiationHistoryResult.NegotiationHistory history) {
        WechatComplaintNegoItemResp resp = new WechatComplaintNegoItemResp()
                .setChannelNegoId(history.getLogId())
                .setContent(history.getOperateDetails())
                .setNegoTime(parseWxTime(history.getOperateTime()));
        if (history.getImageList() != null) {
            resp.setImageUrls(new ArrayList<>(history.getImageList()));
        }
        // 方向映射: 商家回复 → merchant; 用户/平台操作 → user(平台操作非商家发出)
        String operateType = StrUtil.nullToEmpty(history.getOperateType()).toUpperCase();
        resp.setDirection(operateType.contains("MERCHANT") ? DIRECTION_MERCHANT : DIRECTION_USER);
        return resp;
    }

    /// SDK 投诉通知地址 → 标准化响应(通道无返回时返回 null)
    private WechatComplaintNotifyUrlResp toNotifyUrlResp(ComplaintNotifyUrlResult result) {
        if (result == null) {
            return null;
        }
        return new WechatComplaintNotifyUrlResp()
                .setMchid(result.getMchid())
                .setUrl(result.getUrl());
    }

    /// 统一状态映射: PENDING/PROCESSING/PROCESSED → pending/processing/finished, 未知按处理中
    private String mapStatus(String complaintState) {
        if (StrUtil.isBlank(complaintState)) {
            return STATUS_PROCESSING;
        }
        return switch (complaintState.toUpperCase()) {
            case "PENDING" -> STATUS_PENDING;
            case "PROCESSED", "RESOLVED", "COMPLETED" -> STATUS_FINISHED;
            default -> STATUS_PROCESSING;
        };
    }

    /// 微信 V3 时间解析: RFC3339(带偏移)直接转 [OffsetDateTime]; 无偏移字面量按东八区墙钟附加 +08:00
    private OffsetDateTime parseWxTime(String text) {
        if (StrUtil.isBlank(text)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        } catch (DateTimeParseException e) {
            // 无偏移: 先按 ISO 本地时间字面量解析(T 分隔), 再按东八区墙钟格式兜底
            try {
                return LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME).atOffset(CST);
            } catch (DateTimeParseException ex) {
                return LocalDateTime.parse(text, FALLBACK_TIME).atOffset(CST);
            }
        }
    }

    /// 时间窗转微信查询日期参数(yyyy-MM-dd, 按东八区折算)
    private String toDateParam(OffsetDateTime time) {
        return DATE_PARAM.format(time.withOffsetSameInstant(CST).toLocalDate());
    }
}
